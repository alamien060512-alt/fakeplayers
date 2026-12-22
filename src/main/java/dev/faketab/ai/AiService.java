package dev.faketab.ai;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/** Routes each request: cloud API, then embedded model, then the contextual engine. */
public final class AiService implements AutoCloseable {
    public record Reply(String text, AiSettings.Backend backend) {}

    private final AtomicInteger aiLines = new AtomicInteger();
    private final AtomicInteger builtInLines = new AtomicInteger();
    private final ExecutorService httpThreads;
    private final HttpClient http;
    private final CloudBackend cloud;
    private final LocalBackend local;
    private volatile AiSettings settings;
    private volatile ContextualEngine contextual;

    public AiService(Path dataFolder, Logger logger) {
        this.httpThreads = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "FakeTab-Http");
            thread.setDaemon(true);
            return thread;
        });
        this.http = HttpClient.newBuilder()
                .executor(httpThreads)
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.cloud = new CloudBackend(http, logger);
        this.local = new LocalBackend(dataFolder, http, logger);
    }

    public void configure(AiSettings next, ContextualEngine engine) {
        this.settings = next;
        this.contextual = engine;
        if (next.wantsLocal()) local.start(next, false);
    }

    public HttpClient http() {
        return http;
    }

    public LocalBackend local() {
        return local;
    }

    public ContextualEngine contextual() {
        return contextual;
    }

    public AiSettings settings() {
        return settings;
    }

    public void download() {
        local.start(settings, true);
    }

    /** The backend the next request would use. */
    public AiSettings.Backend activeBackend() {
        AiSettings s = settings;
        boolean cloudAllowed = s.mode() == AiSettings.Mode.AUTO || s.mode() == AiSettings.Mode.CLOUD;
        if (cloudAllowed && s.hasKey()) return AiSettings.Backend.CLOUD;
        if (s.wantsLocal() && local.ready()) return AiSettings.Backend.LOCAL;
        return AiSettings.Backend.CONTEXTUAL;
    }

    /** Replies written by a model since startup. */
    public int aiLines() {
        return aiLines.get();
    }

    /** Replies that came from the built-in lines since startup. */
    public int builtInLines() {
        return builtInLines.get();
    }

    /** Never completes exceptionally and always carries a line. */
    public CompletableFuture<Reply> generate(ChatRequest request) {
        return route(request).thenApply(reply -> {
            (reply.backend() == AiSettings.Backend.CONTEXTUAL ? builtInLines : aiLines).incrementAndGet();
            return reply;
        });
    }

    private CompletableFuture<Reply> route(ChatRequest request) {
        AiSettings s = settings;
        ContextualEngine engine = contextual;
        ContextualEngine.Intent intent = ContextualEngine.classify(request.message());
        // Honesty questions are never left to a model.
        if (intent == ContextualEngine.Intent.HONEST_BOT) {
            return CompletableFuture.completedFuture(fallback(engine, intent, request));
        }
        AiSettings.Backend backend = activeBackend();
        if (backend == AiSettings.Backend.CONTEXTUAL) {
            return CompletableFuture.completedFuture(fallback(engine, intent, request));
        }
        CompletableFuture<String> raw = backend == AiSettings.Backend.CLOUD
                ? cloud.complete(s, PromptBuilder.build(request, 1200))
                : local.complete(s, localPrompts(request));
        return raw.handle((text, error) -> OutputSanitizer.clean(text, request.botName(), s.blockedWords())
                .map(clean -> new Reply(clean, backend))
                .orElseGet(() -> fallback(engine, intent, request)));
    }

    /** Less and less context, since token counts are only known once the model sees the text. */
    private static List<PromptBuilder.Prompt> localPrompts(ChatRequest r) {
        ChatRequest bare = new ChatRequest(r.botName(), r.persona(), r.mood(), r.speaker(), r.message(),
                List.of(), List.of(), r.serverName(), r.gamemode(), r.direct());
        return List.of(PromptBuilder.build(r, 500), PromptBuilder.build(r, 250), PromptBuilder.build(r, 100),
                PromptBuilder.build(bare, 0));
    }

    private static Reply fallback(ContextualEngine engine, ContextualEngine.Intent intent, ChatRequest r) {
        return new Reply(engine.reply(intent, r.persona(), r.speaker()), AiSettings.Backend.CONTEXTUAL);
    }

    @Override
    public void close() {
        local.close();
        http.shutdownNow();
        httpThreads.shutdownNow();
    }
}
