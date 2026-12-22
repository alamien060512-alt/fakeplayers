package dev.faketab.model;

public enum Theme {
    GLOBAL, PVP, CASUAL;

    public static Theme parse(String value, Theme fallback) {
        for (Theme theme : values()) {
            if (theme.name().equalsIgnoreCase(value)) return theme;
        }
        return fallback;
    }
}
