package dev.faketab.skin;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Fetches signed skin textures one at a time (rate limits) and caches them in skins-cache.json. */
public final class SkinService implements AutoCloseable {
    /** {@code skin == null} records that the account does not exist. */
    private record Entry(Skin skin, long fetchedAt) {}

    public record Result(Optional<Skin> skin, boolean unknownAccount) {}

    private static final long SPACING_MILLIS = 700;

    private final Path file;
    private final HttpClient http;
    private final Logger logger;
    private final Gson gson = new Gson();
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Result>> pending = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "FakeTab-Skins");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private volatile boolean dirty;

    public SkinService(Path file, HttpClient http, Logger logger) {
        this.file = file;
        this.http = http;
        this.logger = logger;
        worker.execute(this::load);
    }

    public Optional<Skin> cached(String owner) {
        Entry entry = cache.get(owner.toLowerCase(Locale.ROOT));
        return entry == null ? Optional.empty() : Optional.ofNullable(entry.skin());
    }

    /** @param owner a username or UUID */
    public CompletableFuture<Result> fetch(String owner) {
        String key = owner.toLowerCase(Locale.ROOT);
        CompletableFuture<Result> future = new CompletableFuture<>();
        CompletableFuture<Result> existing = pending.putIfAbsent(key, future);
        if (existing != null) return existing;
        future.whenComplete((r, e) -> pending.remove(key));
        try {
            worker.execute(() -> {
                try {
                    future.complete(resolve(key, owner));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    future.complete(new Result(Optional.empty(), false));
                } catch (RuntimeException e) {
                    logger.log(Level.FINE, "Skin lookup failed for " + owner, e);
                    future.complete(new Result(Optional.empty(), false));
                }
            });
        } catch (RejectedExecutionException e) {
            future.complete(new Result(Optional.empty(), false));
        }
        return future;
    }

    private Result resolve(String key, String owner) throws InterruptedException {
        Entry entry = cache.get(key);
        long maxAge = TimeUnit.DAYS.toMillis(7);
        if (entry != null && System.currentTimeMillis() - entry.fetchedAt() < maxAge) {
            return new Result(Optional.ofNullable(entry.skin()), entry.skin() == null);
        }
        Thread.sleep(SPACING_MILLIS);
        Lookup lookup = ashcon(owner);
        if (!lookup.found() && !lookup.missing()) lookup = mojang(owner);
        if (lookup.found()) {
            cache.put(key, new Entry(lookup.skin, System.currentTimeMillis()));
        } else if (lookup.missing()) {
            cache.put(key, new Entry(null, System.currentTimeMillis()));
        } else {
            // Temporary failure: keep serving a stale skin if there is one.
            return new Result(entry == null ? Optional.empty() : Optional.ofNullable(entry.skin()), false);
        }
        dirty = true;
        save();
        return new Result(Optional.ofNullable(lookup.skin), lookup.missing);
    }

    private record Lookup(Skin skin, boolean missing) {
        boolean found() {
            return skin != null;
        }
    }

    private static final Lookup ERROR = new Lookup(null, false);
    private static final Lookup MISSING = new Lookup(null, true);

    private Lookup ashcon(String owner) throws InterruptedException {
        try {
            HttpResponse<String> response = get("https://api.ashcon.app/mojang/v2/user/" + owner);
            if (response.statusCode() == 404) return MISSING;
            if (response.statusCode() != 200) return ERROR;
            JsonObject raw = JsonParser.parseString(response.body()).getAsJsonObject()
                    .getAsJsonObject("textures").getAsJsonObject("raw");
            return new Lookup(new Skin(raw.get("value").getAsString(), raw.get("signature").getAsString()), false);
        } catch (IOException | RuntimeException e) {
            return ERROR;
        }
    }

    private Lookup mojang(String owner) throws InterruptedException {
        try {
            String id = owner.replace("-", "");
            if (!id.matches("[0-9a-fA-F]{32}")) {
                HttpResponse<String> response = get("https://api.mojang.com/users/profiles/minecraft/" + owner);
                if (response.statusCode() == 404 || response.statusCode() == 204) return MISSING;
                if (response.statusCode() != 200) return ERROR;
                id = JsonParser.parseString(response.body()).getAsJsonObject().get("id").getAsString();
            }
            HttpResponse<String> response =
                    get("https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false");
            if (response.statusCode() != 200) return ERROR;
            for (JsonElement element : JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("properties")) {
                JsonObject property = element.getAsJsonObject();
                if (property.get("name").getAsString().equals("textures")) {
                    return new Lookup(new Skin(property.get("value").getAsString(), property.get("signature").getAsString()), false);
                }
            }
            return ERROR;
        } catch (IOException | RuntimeException e) {
            return ERROR;
        }
    }

    private HttpResponse<String> get(String url) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(10))
                        .header("User-Agent", "FakeTabPlayers")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            Map<String, Entry> stored = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<Map<String, Entry>>() {}.getType());
            if (stored != null) stored.forEach(cache::putIfAbsent);
        } catch (IOException | RuntimeException e) {
            logger.warning("Ignoring unreadable skins-cache.json: " + e.getMessage());
        }
    }

    private synchronized void save() {
        if (!dirty) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("skins-cache.json.tmp");
            Files.writeString(tmp, gson.toJson(cache), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            logger.warning("Could not save skins-cache.json: " + e.getMessage());
        }
    }

    @Override
    public void close() {
        worker.shutdownNow();
        save();
    }
}
