package dev.faketab.schedule;

import java.util.Map;

public enum DayPhase {
    MORNING("Morning Rise", new Window(6, 45, 60)),
    AFTERNOON("Afternoon Casual", new Window(12, 65, 80)),
    EVENING("Peak Evening", new Window(17, 85, 95)),
    NIGHT("Late Night Off-Peak", new Window(23, 25, 35));

    public record Window(int startHour, int minPercent, int maxPercent) {}

    private final String title;
    private final Window defaults;

    DayPhase(String title, Window defaults) {
        this.title = title;
        this.defaults = defaults;
    }

    public String title() {
        return title;
    }

    public Window defaults() {
        return defaults;
    }

    /** The phase whose start hour was passed most recently, wrapping at midnight. */
    public static DayPhase at(int hour, Map<DayPhase, Window> windows) {
        DayPhase best = NIGHT;
        int bestAge = 25;
        for (DayPhase phase : values()) {
            int age = Math.floorMod(hour - windows.getOrDefault(phase, phase.defaults).startHour(), 24);
            if (age < bestAge) {
                best = phase;
                bestAge = age;
            }
        }
        return best;
    }
}
