package dev.faketab.ai;

import de.kherud.llama.InferenceParameters;
import de.kherud.llama.LlamaIterator;
import de.kherud.llama.LlamaModel;
import de.kherud.llama.ModelParameters;
import de.kherud.llama.Pair;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * The embedded llama.cpp model. The model is created, used and closed only on one minimum-priority
 * thread, with at most one request waiting behind the running one.
 */
public final class LocalBackend implements AutoCloseable {
    public enum State { IDLE, DOWNLOADING, LOADING, READY, MISSING, LOW_MEMORY, FAILED, CLOSED }

    private final Path dataFolder;
    private final HttpClient http;
    private final Logger logger;
    private final ThreadPoolExecutor inference;

    private volatile State state = State.IDLE;
    private volatile String detail = "not started";
    private volatile boolean closing;
    private volatile AiSettings settings;
    private Thread downloadThread;
    private LlamaModel model; // inference thread only
    private long lastWarning; // inference thread only

    public LocalBackend(Path dataFolder, HttpClient http, Logger logger) {
        this.dataFolder = dataFolder;
        this.http = http;
        this.logger = logger;
        this.inference = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), task -> {
            Thread thread = new Thread(task, "FakeTab-LocalAI");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
    }

    public State state() {
        return state;
    }

    public String detail() {
        return detail;
    }

    public boolean ready() {
        return state == State.READY;
    }

    /**
     * Loads the model, downloading it first if allowed. Returns immediately.
     *
     * @param forceDownload download even when auto-download is off
     */
    public synchronized void start(AiSettings next, boolean forceDownload) {
        if (closing || state == State.DOWNLOADING || state == State.LOADING) return;
        AiSettings previous = settings;
        settings = next;
        if (state == State.READY && previous != null && sameModel(previous, next)) return;

        Path file = resolveModel(next);
        if (Files.isRegularFile(file) && ModelDownloader.isGguf(file)) {
            load(file, next);
            return;
        }
        if (!next.autoDownload() && !forceDownload) {
            set(State.MISSING, "no model at " + file.getFileName() + " (use /faketab ai download)");
            return;
        }
        set(State.DOWNLOADING, "downloading " + next.modelFile());
        Path target = modelsFolder().resolve(Path.of(next.modelFile()).getFileName().toString());
        downloadThread = new Thread(() -> {
            try {
                ModelDownloader.download(http, next.downloadUrl(), target, logger, () -> closing);
                synchronized (this) {
                    if (!closing) load(target, settings);
                }
            } catch (InterruptedException e) {
                set(State.FAILED, "download interrupted");
            } catch (IOException | RuntimeException e) {
                set(State.FAILED, "download failed: " + e.getMessage());
                if (!closing) logger.warning("Model download failed: " + e.getMessage());
            }
        }, "FakeTab-ModelDownload");
        downloadThread.setDaemon(true);
        downloadThread.setPriority(Thread.MIN_PRIORITY);
        downloadThread.start();
    }

    private static boolean sameModel(AiSettings a, AiSettings b) {
        return a.modelFile().equals(b.modelFile()) && a.threads() == b.threads() && a.contextSize() == b.contextSize();
    }

    private Path modelsFolder() {
        return dataFolder.resolve("models");
    }

    /** The configured file, or any .gguf the admin dropped into models/. */
    private Path resolveModel(AiSettings s) {
        Path configured = modelsFolder().resolve(s.modelFile());
        if (Files.isRegularFile(configured)) return configured;
        try (Stream<Path> files = Files.list(modelsFolder())) {
            return files.filter(p -> p.getFileName().toString().endsWith(".gguf"))
                    .sorted(Comparator.comparing(Path::getFileName))
                    .findFirst().orElse(configured);
        } catch (IOException e) {
            return configured;
        }
    }

    private void load(Path file, AiSettings s) {
        set(State.LOADING, "loading " + file.getFileName());
        try {
            inference.execute(() -> {
                closeModel();
                long available = availableMemoryMb();
                if (available >= 0 && available < s.minFreeRamMb()) {
                    set(State.LOW_MEMORY, "only " + available + " MB RAM available");
                    logger.warning("Not loading the local AI model: " + available + " MB RAM available, "
                            + s.minFreeRamMb() + " MB required. Using the contextual engine.");
                    return;
                }
                try {
                    Path natives = prepareNativeDirectory();
                    preloadOpenMp(natives);
                    ModelParameters parameters = new ModelParameters()
                            .setModel(file.toAbsolutePath().toString())
                            .setThreads(s.threads())
                            .setThreadsBatch(s.threads())
                            .setCtxSize(s.contextSize())
                            .setBatchSize(Math.min(256, s.contextSize()))
                            .setParallel(1)
                            .setGpuLayers(0)
                            .setPoll(0) // sleep between tokens instead of busy-waiting on cores
                            .disableLog();
                    model = new LlamaModel(parameters);
                    if (closing) {
                        closeModel();
                        return;
                    }
                    set(State.READY, file.getFileName().toString());
                    logger.info("Local AI ready: " + file.getFileName() + " on " + s.threads() + " threads");
                } catch (Throwable t) { // includes UnsatisfiedLinkError on unsupported platforms
                    set(State.FAILED, "load failed: " + explain(t));
                    logger.log(Level.WARNING, "Could not load the local AI model (" + detail
                            + "); using the contextual engine", t);
                }
            });
        } catch (RejectedExecutionException e) {
            set(State.FAILED, "inference thread busy, try again");
        }
    }

    /**
     * A JVM refuses to load one native library path into two class loaders, so each plugin load
     * extracts into its own directory. Must run before the LlamaModel class is initialised.
     */
    private Path prepareNativeDirectory() throws IOException {
        Path root = dataFolder.resolve("native");
        if (Files.isDirectory(root)) {
            try (Stream<Path> old = Files.walk(root)) {
                old.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(root)).forEach(p -> p.toFile().delete());
            }
        }
        Path own = Files.createDirectories(root.resolve(UUID.randomUUID().toString()));
        System.setProperty("de.kherud.llama.tmpdir", own.toAbsolutePath().toString());
        return own;
    }

    /**
     * llama.cpp needs libgomp.so.1, which many container images lack. A copy the admin put in lib/
     * is loaded first; the dynamic linker then satisfies the dependency with it.
     */
    private void preloadOpenMp(Path natives) {
        Path provided = dataFolder.resolve("lib").resolve("libgomp.so.1");
        if (!Files.isRegularFile(provided)) return;
        try {
            // Load a per-run copy: one path cannot be loaded by two class loaders (/reload).
            Path copy = Files.copy(provided, natives.resolve("libgomp.so.1"));
            System.load(copy.toAbsolutePath().toString());
            logger.info("Loaded libgomp.so.1 from " + provided);
        } catch (IOException | UnsatisfiedLinkError e) {
            logger.warning("Could not load " + provided + ": " + e.getMessage());
        }
    }

    /**
     * The llama loader reports any failure as "No native library found". Loading the library again
     * by hand yields the linker's real reason. Only used after loading has already failed.
     */
    private String explain(Throwable failure) {
        String arch = System.getProperty("os.arch").equals("amd64") ? "x86_64" : System.getProperty("os.arch");
        String resource = "/de/kherud/llama/Linux/" + arch + "/libjllama.so";
        if (failure instanceof UnsatisfiedLinkError && System.getProperty("os.name").equals("Linux")) {
            try (var library = LocalBackend.class.getResourceAsStream(resource)) {
                if (library != null) {
                    Path probe = Files.createTempDirectory(Files.createDirectories(dataFolder.resolve("native")), "probe")
                            .resolve("libjllama.so");
                    Files.copy(library, probe);
                    System.load(probe.toAbsolutePath().toString());
                }
            } catch (UnsatisfiedLinkError reason) {
                String message = String.valueOf(reason.getMessage());
                message = message.substring(message.indexOf(": ") + 2); // drop the long file path
                return message.contains("libgomp")
                        ? message + ". Put libgomp.so.1 in " + dataFolder.resolve("lib") + " and restart"
                        : message;
            } catch (IOException ignored) {
                // keep the original message
            }
        }
        return String.valueOf(failure.getMessage());
    }

    /** MemAvailable on Linux; -1 when unknown. */
    private static long availableMemoryMb() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
                if (line.startsWith("MemAvailable:")) return Long.parseLong(line.replaceAll("\\D", "")) / 1024;
            }
        } catch (IOException | NumberFormatException ignored) {
        }
        return -1;
    }

    /**
     * Completes with null when the model is not ready, the queue is full, or generation fails.
     *
     * @param prompts the same request from most to least detailed; the first that fits is used
     */
    public CompletableFuture<String> complete(AiSettings s, List<PromptBuilder.Prompt> prompts) {
        CompletableFuture<String> future = new CompletableFuture<>();
        if (!ready() || closing) {
            future.complete(null);
            return future;
        }
        try {
            inference.execute(() -> {
                try {
                    future.complete(generate(s, prompts));
                } catch (Throwable t) {
                    warn("Local AI could not answer, using a built-in line: " + t);
                    future.complete(null);
                }
            });
        } catch (RejectedExecutionException busy) {
            future.complete(null);
        }
        return future;
    }

    /** Small models copy the register of example turns far better than they follow instructions. */
    private static List<Pair<String, String>> examplesThen(String user) {
        return List.of(
                new Pair<>("user", "Sam says: what are you doing"),
                new Pair<>("assistant", "just mining for iron rn, hbu"),
                new Pair<>("user", "Sam says: i finally finished my house"),
                new Pair<>("assistant", "w, send coords i wanna see it"),
                new Pair<>("user", "Sam says: a creeper blew up my farm"),
                new Pair<>("assistant", "nah thats so unlucky bro"),
                new Pair<>("user", user));
    }

    /** The templated text of the first prompt that leaves room for the reply, or null. */
    private String fitting(AiSettings s, List<PromptBuilder.Prompt> prompts) {
        for (PromptBuilder.Prompt prompt : prompts) {
            // applyTemplate uses the chat template stored in the GGUF, so Qwen and Llama both work.
            String text = model.applyTemplate(new InferenceParameters("")
                    .setMessages(prompt.system(), examplesThen(prompt.user())));
            if (model.encode(text).length + s.maxTokens() < s.contextSize()) return text;
        }
        return null;
    }

    private void warn(String text) {
        long now = System.currentTimeMillis();
        if (now - lastWarning > 60_000) { // don't flood the console
            lastWarning = now;
            logger.warning(text);
        }
    }

    private String generate(AiSettings s, List<PromptBuilder.Prompt> prompts) {
        if (model == null || closing) return null;
        String text = fitting(s, prompts);
        if (text == null) {
            warn("Local AI prompt does not fit; raise ai.local.context-size (now " + s.contextSize() + ")");
            return null;
        }

        InferenceParameters parameters = new InferenceParameters(text)
                .setNPredict(s.maxTokens())
                .setTemperature(s.temperature())
                .setTopP(0.9f)
                .setMinP(0.05f)
                .setRepeatPenalty(1.15f)
                .setStopStrings("\n", "<|im_end|>", "<|eot_id|>");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(s.localTimeoutSeconds());
        StringBuilder out = new StringBuilder();
        LlamaIterator tokens = model.generate(parameters).iterator();
        while (tokens.hasNext()) {
            out.append(tokens.next().text);
            if (closing || System.nanoTime() > deadline) {
                tokens.cancel();
                return null;
            }
        }
        return out.toString();
    }

    private void closeModel() {
        if (model != null) {
            model.close();
            model = null;
        }
    }

    private void set(State next, String text) {
        if (state == State.CLOSED) return;
        state = next;
        detail = text;
    }

    /** Frees native memory and stops the threads. */
    @Override
    public void close() {
        synchronized (this) {
            if (closing) return;
            closing = true;
            if (downloadThread != null) downloadThread.interrupt();
        }
        inference.getQueue().clear();
        try {
            inference.execute(this::closeModel); // runs after any generation in progress
        } catch (RejectedExecutionException e) {
            logger.warning("Could not schedule local AI shutdown");
        }
        inference.shutdown();
        try {
            if (!inference.awaitTermination(15, TimeUnit.SECONDS)) {
                logger.warning("Local AI did not stop within 15 s");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        state = State.CLOSED;
    }
}
