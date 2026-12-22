package dev.faketab.profile;

import dev.faketab.model.Theme;

import java.util.Optional;
import java.util.Random;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Procedural, themed Minecraft usernames. */
public final class NameGenerator {
    private static final Pattern VALID = Pattern.compile("[a-zA-Z0-9_]{2,16}");

    private static final String[] GLOBAL = {"Kairo", "Nolan", "Toby", "Vexel", "Jaxon", "Ezra", "Finn", "Rowan",
            "Asher", "Milo", "Dax", "Orion", "Kade", "Zane", "Remy", "Silas", "Niko", "Theo", "Brody", "Lux",
            "Cyrus", "Jude", "Knox", "Arlo", "Reid", "Ronan", "Beck", "Ivo", "Soren", "Elio"};
    private static final String[] PVP = {"Kryo", "Vortex", "Soren", "Ryze", "Hazey", "Frost", "Zyph", "Nova",
            "Reap", "Volt", "Blitz", "Vyn", "Axiom", "Drift", "Phantom", "Rage", "Toxic", "Swift", "Ember",
            "Cryo", "Venom", "Skyzo", "Kyro", "Zenk", "Wraith", "Flux", "Hex", "Jolt"};
    private static final String[] CASUAL = {"Milo", "Luna", "Aiden", "Sora", "Willow", "Pip", "Maple", "Juniper",
            "Ollie", "Clover", "Hazel", "Finch", "Poppy", "River", "Nori", "Mochi", "Ivy", "Bean", "Sunny",
            "Robin", "Olive", "Pebble", "Misty", "Skye", "Fern", "Kiwi", "Honey", "Cedar"};

    private final Random random;

    public NameGenerator(Random random) {
        this.random = random;
    }

    public static boolean isValid(String name) {
        return name != null && VALID.matcher(name).matches();
    }

    /** A valid name for which {@code taken} is false, or empty if none was found. */
    public Optional<String> generate(Theme theme, Predicate<String> taken) {
        for (int attempt = 0; attempt < 500; attempt++) {
            String name = candidate(theme);
            // After many collisions, add digits to widen the name space.
            if (attempt > 100) name = name + random.nextInt(1000);
            if (name.length() > 16) name = name.substring(0, 16);
            if (isValid(name) && !taken.test(name)) return Optional.of(name);
        }
        return Optional.empty();
    }

    private String candidate(Theme theme) {
        return switch (theme) {
            case GLOBAL -> {
                String base = pick(GLOBAL);
                yield switch (random.nextInt(6)) {
                    case 0 -> base + "MC";
                    case 1 -> "x" + base + "_";
                    case 2 -> base + "Builds";
                    case 3 -> base + "_" + twoDigits();
                    case 4 -> base + pick(GLOBAL);
                    default -> "Its" + base;
                };
            }
            case PVP -> {
                String base = pick(PVP);
                yield switch (random.nextInt(6)) {
                    case 0 -> "z" + base;
                    case 1 -> "Itz" + base + "_";
                    case 2 -> "q" + base;
                    case 3 -> "Not" + base;
                    case 4 -> base + "PvP";
                    default -> "v" + base + twoDigits();
                };
            }
            case CASUAL -> {
                String base = pick(CASUAL);
                yield switch (random.nextInt(6)) {
                    case 0 -> base + "Craft";
                    case 1 -> base + "_" + twoDigits();
                    case 2 -> base + "Playz";
                    case 3 -> base + pick(CASUAL);
                    case 4 -> base + "Builds";
                    default -> base.toLowerCase(java.util.Locale.ROOT) + "_" + pick(CASUAL).toLowerCase(java.util.Locale.ROOT);
                };
            }
        };
    }

    private String pick(String[] values) {
        return values[random.nextInt(values.length)];
    }

    private String twoDigits() {
        return String.format("%02d", random.nextInt(100));
    }
}
