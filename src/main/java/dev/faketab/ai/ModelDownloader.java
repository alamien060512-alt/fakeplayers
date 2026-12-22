package dev.faketab.ai;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/** Streams a GGUF file to disk with progress logging. Blocking; call off the server threads. */
public final class ModelDownloader {
    private ModelDownloader() {}

    public static void download(HttpClient http, String url, Path target, Logger logger, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        logger.info("Downloading local AI model from " + url);
        HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
            long total = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            long done = 0;
            int nextPercent = 10;
            long nextBytes = 50L << 20;
            try (OutputStream out = Files.newOutputStream(part)) {
                byte[] buffer = new byte[1 << 16];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (cancelled.getAsBoolean()) throw new IOException("cancelled");
                    out.write(buffer, 0, read);
                    done += read;
                    if (total > 0 && done * 100 / total >= nextPercent) {
                        logger.info("Model download " + done * 100 / total + "% (" + (done >> 20) + " / " + (total >> 20) + " MB)");
                        nextPercent += 10;
                    } else if (total <= 0 && done >= nextBytes) {
                        logger.info("Model download " + (done >> 20) + " MB");
                        nextBytes += 50L << 20;
                    }
                }
            }
            if (total > 0 && done != total) throw new IOException("incomplete download (" + done + " of " + total + " bytes)");
            if (!isGguf(part)) throw new IOException("downloaded file is not a GGUF model");
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            logger.info("Model saved to " + target);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    public static boolean isGguf(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return "GGUF".equals(new String(in.readNBytes(4), StandardCharsets.US_ASCII));
        } catch (IOException e) {
            return false;
        }
    }
}
