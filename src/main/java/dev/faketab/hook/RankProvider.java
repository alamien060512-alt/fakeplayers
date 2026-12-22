package dev.faketab.hook;

import dev.faketab.Settings;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.Locale;
import java.util.function.Supplier;

/** Prefix and suffix from config.yml. */
public class RankProvider {
    public record Decoration(Component prefix, Component suffix) {}

    private final Supplier<Settings> settings;

    public RankProvider(Supplier<Settings> settings) {
        this.settings = settings;
    }

    public Decoration decoration(String group) {
        Settings.Rank rank = settings.get().ranks().get(group.toLowerCase(Locale.ROOT));
        if (rank == null) return new Decoration(Component.empty(), Component.empty());
        MiniMessage mini = MiniMessage.miniMessage();
        return new Decoration(mini.deserialize(rank.prefix()), mini.deserialize(rank.suffix()));
    }
}
