package dev.faketab.ai;

import java.util.List;

public record AiSettings(
        Mode mode,
        String cloudUrl, String apiKey, String cloudModel, int cloudTimeoutSeconds,
        String modelFile, String downloadUrl, boolean autoDownload,
        int threads, int contextSize, int maxTokens, float temperature, int localTimeoutSeconds,
        int minFreeRamMb,
        List<String> blockedWords) {

    public enum Mode { AUTO, LOCAL, CLOUD, OFFLINE }

    public enum Backend { CLOUD, LOCAL, CONTEXTUAL }

    public boolean hasKey() {
        return !apiKey.isBlank();
    }

    /** Whether this configuration should try to load the embedded model. */
    public boolean wantsLocal() {
        return mode == Mode.LOCAL || mode == Mode.AUTO && !hasKey();
    }
}
