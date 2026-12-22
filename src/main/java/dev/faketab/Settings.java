package dev.faketab;

import dev.faketab.ai.AiSettings;
import dev.faketab.model.Enums;
import dev.faketab.model.Theme;
import dev.faketab.schedule.DayPhase;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Immutable snapshot of config.yml, safe to read from any thread. */
public record Settings(
        String serverName, String gamemode,
        int initialCount, Theme defaultTheme, List<String> groups, Range ping,
        String tabFormat, String tabHeader, String tabFooter, int syncSeconds, int pingRange,
        Map<String, Rank> ranks,
        boolean spoofCount, boolean spoofHover, int maxHover,
        boolean scheduleEnabled, ZoneId zone, int capacity, int rerollMinutes, Range joinDelay, Range session,
        int holdMinutes, Map<DayPhase, DayPhase.Window> phases,
        int autoscaleTarget, boolean autoscaleGenerate,
        boolean chatEnabled, boolean joinQuitMessages, String chatFormat, int historySize,
        double replyChance, double randomReplyChance, double mentionReplyChance, int replyCooldownSeconds,
        Range ambient, boolean welcomeWave, double deathReactChance, double advancementReactChance,
        boolean simulationEnabled, Range simulation,
        Range startingBalance, boolean payWithdraws,
        AiSettings ai,
        List<String> skinPool) {

    public record Range(int min, int max) {
        public int random() {
            return min >= max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
        }
    }

    public record Rank(String prefix, String suffix) {}

    private static Range range(FileConfiguration c, String path, String minKey, String maxKey, int min, int max) {
        int low = Math.max(0, c.getInt(path + minKey, min));
        return new Range(low, Math.max(low, c.getInt(path + maxKey, max)));
    }

    public static Settings from(FileConfiguration c) {
        Map<String, Rank> ranks = new HashMap<>();
        ConfigurationSection rankSection = c.getConfigurationSection("ranks");
        if (rankSection != null) {
            for (String key : rankSection.getKeys(false)) {
                ranks.put(key.toLowerCase(Locale.ROOT),
                        new Rank(rankSection.getString(key + ".prefix", ""), rankSection.getString(key + ".suffix", "")));
            }
        }
        Map<DayPhase, DayPhase.Window> phases = new EnumMap<>(DayPhase.class);
        for (DayPhase phase : DayPhase.values()) {
            String base = "schedule.phases." + phase.name().toLowerCase(Locale.ROOT) + ".";
            DayPhase.Window def = phase.defaults();
            phases.put(phase, new DayPhase.Window(
                    Math.floorMod(c.getInt(base + "start", def.startHour()), 24),
                    c.getInt(base + "min", def.minPercent()),
                    c.getInt(base + "max", def.maxPercent())));
        }
        ZoneId zone = ZoneId.systemDefault();
        String zoneName = c.getString("schedule.timezone", "");
        if (!zoneName.isBlank()) {
            try {
                zone = ZoneId.of(zoneName);
            } catch (Exception ignored) {
                // keep the server zone
            }
        }
        List<String> groups = new ArrayList<>(c.getStringList("generator.groups"));
        if (groups.isEmpty()) groups.add("default");

        return new Settings(
                c.getString("server.name", "our server"),
                c.getString("server.gamemode", "survival"),
                c.getInt("generator.initial-count", 30),
                Theme.parse(c.getString("generator.default-theme"), Theme.GLOBAL),
                List.copyOf(groups),
                range(c, "generator.ping-", "min", "max", 25, 140),
                c.getString("tab.format", "<prefix><name><suffix>"),
                c.getString("tab.header", ""),
                c.getString("tab.footer", ""),
                Math.max(1, c.getInt("tab.sync-seconds", 5)),
                Math.max(0, c.getInt("tab.ping-fluctuate-range", 12)),
                Map.copyOf(ranks),
                c.getBoolean("server-list.spoof-count", true),
                c.getBoolean("server-list.spoof-hover", true),
                c.getInt("server-list.max-hover-players", 12),
                c.getBoolean("schedule.enabled", true),
                zone,
                Math.max(0, c.getInt("schedule.capacity", 0)),
                Math.max(1, c.getInt("schedule.reroll-minutes", 10)),
                range(c, "schedule.join-delay-seconds.", "min", "max", 4, 25),
                range(c, "schedule.session-minutes.", "min", "max", 15, 120),
                Math.max(1, c.getInt("schedule.manual-hold-minutes", 60)),
                phases,
                Math.max(0, c.getInt("autoscale.target", 0)),
                c.getBoolean("autoscale.auto-generate", true),
                c.getBoolean("chat.enabled", true),
                c.getBoolean("chat.join-quit-messages", true),
                c.getString("chat.format", "<name>: <message>"),
                Math.max(1, c.getInt("chat.history-size", 8)),
                c.getDouble("chat.reply-chance", 0.25),
                c.getDouble("chat.random-reply-chance", 0.04),
                c.getDouble("chat.mention-reply-chance", 0.95),
                Math.max(0, c.getInt("chat.reply-cooldown-seconds", 6)),
                range(c, "chat.ambient.", "min-seconds", "max-seconds", 45, 180),
                c.getBoolean("chat.welcome-wave", true),
                c.getDouble("chat.react-death-chance", 0.3),
                c.getDouble("chat.react-advancement-chance", 0.3),
                c.getBoolean("simulation.enabled", true),
                range(c, "simulation.", "min-seconds", "max-seconds", 180, 600),
                range(c, "economy.starting-balance.", "min", "max", 150, 25000),
                c.getBoolean("economy.pay-withdraws-money", false),
                new AiSettings(
                        Enums.parse(AiSettings.Mode.class, c.getString("ai.mode")).orElse(AiSettings.Mode.AUTO),
                        c.getString("ai.cloud.url", ""),
                        c.getString("ai.cloud.api-key", "").trim(),
                        c.getString("ai.cloud.model", ""),
                        Math.max(1, c.getInt("ai.cloud.timeout-seconds", 15)),
                        c.getString("ai.local.model-file", "qwen2.5-0.5b-instruct-q4_k_m.gguf"),
                        c.getString("ai.local.download-url", ""),
                        c.getBoolean("ai.local.auto-download", true),
                        Math.max(1, c.getInt("ai.local.threads", 2)),
                        Math.max(128, c.getInt("ai.local.context-size", 512)),
                        Math.max(1, c.getInt("ai.local.max-tokens", 45)),
                        (float) c.getDouble("ai.local.temperature", 0.7),
                        Math.max(5, c.getInt("ai.local.timeout-seconds", 30)),
                        Math.max(0, c.getInt("ai.local.min-free-ram-mb", 768)),
                        c.getStringList("chat.blocked-words")),
                c.getStringList("skins.fallback-pool"));
    }
}
