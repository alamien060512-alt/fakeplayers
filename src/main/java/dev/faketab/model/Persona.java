package dev.faketab.model;

public enum Persona {
    MINER("mining, caves, diamonds and ores"),
    BUILDER("building bases and collecting blocks"),
    PVPER("pvp, fights, gear and duels"),
    FARMER("farms, crops and animals"),
    TRADER("trading, prices and villagers"),
    EXPLORER("exploring, structures and biomes"),
    CASUAL("just hanging out");

    private final String interests;

    Persona(String interests) {
        this.interests = interests;
    }

    public String interests() {
        return interests;
    }

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
