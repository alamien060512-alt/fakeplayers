package dev.faketab.ai;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/** Routes each request: cloud API, then embedded model, then the contextual engine. */
public final class AiService implements AutoCloseable {
    public record Reply(String text, AiSettings.Backend backend) {}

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

    /** Never completes exceptionally and always carries a line. */
    public CompletableFuture<Reply> generate(ChatRequest request) {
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
        // About three characters per token, leaving room for the system prompt and reply.
        int historyChars = backend == AiSettings.Backend.LOCAL
                ? Math.max(0, (s.contextSize() - s.maxTokens() - 200) * 3 - 200)
                : 1200;
        PromptBuilder.Prompt prompt = PromptBuilder.build(request, historyChars);
        CompletableFuture<String> raw = backend == AiSettings.Backend.CLOUD
                ? cloud.complete(s, prompt)
                : local.complete(s, prompt);
        return raw.handle((text, error) -> OutputSanitizer.clean(text, request.botName(), s.blockedWords())
                .map(clean -> new Reply(clean, backend))
                .orElseGet(() -> fallback(engine, intent, request)));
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
