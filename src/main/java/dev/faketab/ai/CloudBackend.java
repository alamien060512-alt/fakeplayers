package dev.faketab.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.logging.Logger;

/** Any OpenAI-compatible chat completions endpoint. */
public final class CloudBackend {
    private final HttpClient http;
    private final Logger logger;
    private final Semaphore inFlight = new Semaphore(3);
    private volatile long lastWarning;

    public CloudBackend(HttpClient http, Logger logger) {
        this.http = http;
        this.logger = logger;
    }

    /** Completes with null on any failure. */
    public CompletableFuture<String> complete(AiSettings settings, PromptBuilder.Prompt prompt) {
        if (!inFlight.tryAcquire()) return CompletableFuture.completedFuture(null);
        CompletableFuture<String> result;
        try {
            JsonObject body = new JsonObject();
            body.addProperty("model", settings.cloudModel());
            body.addProperty("max_tokens", Math.max(settings.maxTokens(), 60));
            body.addProperty("temperature", settings.temperature());
            JsonArray messages = new JsonArray();
            messages.add(message("system", prompt.system()));
            messages.add(message("user", prompt.user()));
            body.add("messages", messages);

            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(settings.cloudUrl()))
                    .timeout(Duration.ofSeconds(settings.cloudTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
            if (settings.hasKey()) request.header("Authorization", "Bearer " + settings.apiKey());

            result = http.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString())
                    .thenApply(response -> {
                        if (response.statusCode() / 100 != 2) {
                            warn("Cloud AI returned HTTP " + response.statusCode());
                            return null;
                        }
                        return JsonParser.parseString(response.body()).getAsJsonObject()
                                .getAsJsonArray("choices").get(0).getAsJsonObject()
                                .getAsJsonObject("message").get("content").getAsString();
                    })
                    .exceptionally(error -> {
                        warn("Cloud AI request failed: " + error.getMessage());
                        return null;
                    });
        } catch (RuntimeException e) {
            warn("Cloud AI request could not be built: " + e.getMessage());
            result = CompletableFuture.completedFuture(null);
        }
        return result.whenComplete((value, error) -> inFlight.release());
    }

    private static JsonObject message(String role, String content) {
        JsonObject object = new JsonObject();
        object.addProperty("role", role);
        object.addProperty("content", content);
        return object;
    }

    private void warn(String text) {
        long now = System.currentTimeMillis();
        if (now - lastWarning > 60_000) { // don't flood the console
            lastWarning = now;
            logger.warning(text);
        }
    }
}
