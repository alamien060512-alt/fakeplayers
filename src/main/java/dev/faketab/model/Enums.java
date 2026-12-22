package dev.faketab.model;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

public final class Enums {
    private Enums() {}

    public static <E extends Enum<E>> Optional<E> parse(Class<E> type, String value) {
        if (value == null) return Optional.empty();
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(value)) return Optional.of(constant);
        }
        return Optional.empty();
    }

    public static <E extends Enum<E>> E random(Class<E> type) {
        E[] values = type.getEnumConstants();
        return values[ThreadLocalRandom.current().nextInt(values.length)];
    }

    public static <E extends Enum<E>> List<String> names(Class<E> type) {
        return Arrays.stream(type.getEnumConstants()).map(e -> e.name().toLowerCase(Locale.ROOT)).toList();
    }
}
