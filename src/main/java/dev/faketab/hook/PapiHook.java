package dev.faketab.hook;

import dev.faketab.FakeTabPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/** %faketab_...% placeholders. Only loaded if PlaceholderAPI is present. */
public final class PapiHook extends PlaceholderExpansion {
    private final FakeTabPlugin plugin;

    public PapiHook(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "faketab";
    }

    @Override
    public String getAuthor() {
        return "FakeTabPlayers";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        var fakes = plugin.fakes();
        return switch (params.toLowerCase(java.util.Locale.ROOT)) {
            case "online" -> String.valueOf(fakes.activeCount());
            case "total" -> String.valueOf(fakes.activeCount() + fakes.realCount());
            case "real" -> String.valueOf(fakes.realCount());
            case "target" -> String.valueOf(plugin.scheduler().target());
            case "schedule" -> plugin.scheduler().label();
            case "ai_mode" -> plugin.ai().activeBackend().name();
            default -> null;
        };
    }
}
