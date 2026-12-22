package dev.faketab.model;

public enum Mood {
    FRIENDLY, HELPFUL, FUNNY, NEUTRAL, SILENT, CHILL;

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
