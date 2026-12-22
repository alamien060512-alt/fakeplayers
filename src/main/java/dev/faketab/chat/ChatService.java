package dev.faketab.chat;

import dev.faketab.FakeTabPlugin;
import dev.faketab.Settings;
import dev.faketab.ai.BotQuestion;
import dev.faketab.ai.ChatRequest;
import dev.faketab.ai.ContextualEngine;
import dev.faketab.ai.OutputSanitizer;
import dev.faketab.model.FakeProfile;
import dev.faketab.model.Mood;
import dev.faketab.profile.ActiveFake;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/** Public chat, private messages and waves. Methods run on the global region thread. */
public final class ChatService {
    public enum Wave { GG, WELCOME, HYPE, F }

    private record Conversation(UUID player, String bot) {}

    private static final int DM_MEMORY = 8;

    private final FakeTabPlugin plugin;
    private final Deque<String> history = new ArrayDeque<>();
    private final Map<Conversation, Deque<String>> conversations = new ConcurrentHashMap<>();
    private final Map<UUID, String> replyTargets = new ConcurrentHashMap<>();
    private final Set<String> typing = ConcurrentHashMap.newKeySet();
    private long lastReplyAt;
    private int playerMessages;
    private long nextAmbientAt;
    private String lastSpeaker;

    public ChatService(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    private void record(String line) {
        history.addLast(line);
        while (history.size() > plugin.settings().historySize()) history.removeFirst();
    }

    private static boolean roll(double chance) {
        return ThreadLocalRandom.current().nextDouble() < chance;
    }

    private static <T> T pick(List<T> list) {
        return list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    private List<ActiveFake> talkers() {
        return plugin.fakes().activeFakes().stream()
                .filter(f -> !typing.contains(f.profile().name()))
                .filter(f -> f.profile().mood() != Mood.SILENT || roll(0.1))
                .toList();
    }

    private ChatRequest request(FakeProfile bot, String speaker, String message, List<String> context, boolean direct) {
        Settings s = plugin.settings();
        List<String> online = new ArrayList<>(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        online.addAll(plugin.fakes().activeNames());
        return new ChatRequest(bot.name(), bot.persona(), bot.mood(), speaker, message, context, online,
                s.serverName(), s.gamemode(), direct);
    }

    private static boolean mentions(String message, String name) {
        return Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(name) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE)
                .matcher(message).find();
    }

    /** Real chat messages that reached the plugin since startup. */
    public int playerMessages() {
        return playerMessages;
    }

    public void onRealChat(String speaker, String message) {
        playerMessages++;
        List<String> context = List.copyOf(history);
        record(speaker + ": " + message);
        Settings s = plugin.settings();
        if (!s.chatEnabled() || plugin.fakes().activeCount() == 0) return;

        ActiveFake mentioned = plugin.fakes().activeFakes().stream()
                .filter(f -> mentions(message, f.profile().name()))
                .findFirst().orElse(null);
        boolean botQuestion = BotQuestion.matches(message);
        ActiveFake responder;
        long now = System.currentTimeMillis();
        if (botQuestion && mentioned == null && Bukkit.getOnlinePlayers().stream()
                .anyMatch(p -> mentions(message, p.getName()))) {
            return; // they are asking about a real player, not about a fake
        }
        if (botQuestion) {
            // Always answered, and honestly: by the bot named, else the last one to talk.
            responder = mentioned != null ? mentioned
                    : plugin.fakes().online(lastSpeaker == null ? "" : lastSpeaker)
                    .orElseGet(() -> pick(List.copyOf(plugin.fakes().activeFakes())));
        } else if (mentioned != null) {
            responder = roll(s.mentionReplyChance()) ? mentioned : null;
        } else {
            if (now - lastReplyAt < s.replyCooldownSeconds() * 1000L) return;
            ContextualEngine.Intent intent = ContextualEngine.classify(message);
            boolean prompting = message.endsWith("?") || intent != ContextualEngine.Intent.GENERAL;
            List<ActiveFake> talkers = talkers();
            responder = !talkers.isEmpty() && roll(prompting ? s.replyChance() : s.randomReplyChance())
                    ? pick(talkers) : null;
        }
        if (responder == null) return;
        lastReplyAt = now;
        speakWith(responder.profile(), request(responder.profile(), speaker, message, context, false));
    }

    /** Generates a public line and posts it after a typing delay. */
    private void speakWith(FakeProfile bot, ChatRequest request) {
        if (!typing.add(bot.name())) return;
        plugin.ai().generate(request).thenAccept(reply -> plugin.runGlobalLater(
                OutputSanitizer.typingDelayMillis(reply.text()), () -> {
                    typing.remove(bot.name());
                    say(bot.name(), reply.text());
                }));
    }

    /** Posts immediately if the fake player is online. */
    public boolean say(String botName, String text) {
        ActiveFake fake = plugin.fakes().online(botName).orElse(null);
        if (fake == null) return false;
        FakeProfile p = fake.profile();
        var decoration = plugin.ranks().decoration(p.group());
        var line = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(
                plugin.settings().chatFormat(),
                Placeholder.component("prefix", decoration.prefix()),
                Placeholder.unparsed("name", p.name()),
                Placeholder.component("suffix", decoration.suffix()),
                Placeholder.unparsed("message", text));
        Bukkit.getServer().sendMessage(line);
        record(p.name() + ": " + text);
        lastSpeaker = p.name();
        return true;
    }

    public boolean chatNow(String botName) {
        List<ActiveFake> talkers = botName == null ? List.copyOf(plugin.fakes().activeFakes())
                : plugin.fakes().online(botName).map(List::of).orElse(List.of());
        if (talkers.isEmpty()) return false;
        FakeProfile bot = pick(talkers).profile();
        speakWith(bot, request(bot, null, null, List.copyOf(history), false));
        return true;
    }

    /** Unprompted chatter, only while somebody is there to read it. */
    public void tick() {
        Settings s = plugin.settings();
        long now = System.currentTimeMillis();
        if (now < nextAmbientAt) return;
        boolean first = nextAmbientAt == 0;
        nextAmbientAt = now + s.ambient().random() * 1000L;
        if (first || !s.chatEnabled() || Bukkit.getOnlinePlayers().isEmpty()) return;
        List<ActiveFake> talkers = talkers();
        if (!talkers.isEmpty()) chatNow(pick(talkers).profile().name());
    }

    /** Several fakes react a few seconds apart. Uses canned lines so it is instant. */
    public int wave(Wave wave, String subject, int min, int max, long firstDelay, long lastDelay) {
        List<ActiveFake> bots = new ArrayList<>(plugin.fakes().activeFakes());
        Collections.shuffle(bots);
        int count = Math.min(bots.size(), ThreadLocalRandom.current().nextInt(min, max + 1));
        ContextualEngine.Intent intent = ContextualEngine.Intent.valueOf(wave.name());
        for (int i = 0; i < count; i++) {
            FakeProfile bot = bots.get(i).profile();
            long delay = ThreadLocalRandom.current().nextLong(firstDelay, lastDelay + 1);
            String line = plugin.ai().contextual().reply(intent, bot.persona(), subject);
            plugin.runGlobalLater(delay, () -> say(bot.name(), line));
        }
        return count;
    }

    public int wave(Wave wave) {
        List<Player> players = List.copyOf(Bukkit.getOnlinePlayers());
        String subject = players.isEmpty() ? "" : pick(players).getName();
        return wave(wave, subject, 3, 6, 500, 7000);
    }

    public void welcome(String newcomer) {
        if (plugin.settings().chatEnabled() && plugin.settings().welcomeWave()) {
            wave(Wave.WELCOME, newcomer, 1, 3, 2000, 8000);
        }
    }

    /** A real player messaged an online fake. */
    public void directMessage(Player player, String botName, String message) {
        ActiveFake fake = plugin.fakes().online(botName).orElse(null);
        if (fake == null) return;
        FakeProfile bot = fake.profile();
        replyTargets.put(player.getUniqueId(), bot.name());
        player.sendMessage(plugin.messages().format("format.dm-to",
                Placeholder.unparsed("name", bot.name()), Placeholder.unparsed("message", message)));

        Deque<String> memory = conversations.computeIfAbsent(
                new Conversation(player.getUniqueId(), bot.name()), k -> new ArrayDeque<>());
        List<String> context = List.copyOf(memory);
        remember(memory, player.getName() + ": " + message);
        ChatRequest request = request(bot, player.getName(), message, context, true);
        UUID id = player.getUniqueId();
        plugin.ai().generate(request).thenAccept(reply -> plugin.runGlobalLater(
                OutputSanitizer.typingDelayMillis(reply.text()), () -> {
                    remember(memory, bot.name() + ": " + reply.text());
                    deliver(id, bot.name(), reply.text());
                }));
    }

    private static void remember(Deque<String> memory, String line) {
        memory.addLast(line);
        while (memory.size() > DM_MEMORY) memory.removeFirst();
    }

    /** Shows a private message from a fake to a real player. */
    public boolean deliver(UUID playerId, String botName, String text) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null || plugin.fakes().online(botName).isEmpty()) return false;
        replyTargets.put(playerId, botName);
        player.sendMessage(plugin.messages().format("format.dm-from",
                Placeholder.unparsed("name", botName), Placeholder.unparsed("message", text)));
        return true;
    }

    /** The fake player that /r should reach, or null. */
    public String replyTarget(UUID player) {
        return replyTargets.get(player);
    }

    /** The player is now talking to a real person, so /r belongs to the server again. */
    public void forgetReplyTarget(UUID player) {
        replyTargets.remove(player);
    }

    public void forget(UUID player) {
        replyTargets.remove(player);
        conversations.keySet().removeIf(c -> c.player().equals(player));
    }

    public void onDeath(String victim) {
        if (plugin.settings().chatEnabled() && roll(plugin.settings().deathReactChance())) {
            wave(Wave.F, victim, 1, 2, 2000, 6000);
        }
    }

    public void onAdvancement(String player) {
        if (plugin.settings().chatEnabled() && roll(plugin.settings().advancementReactChance())) {
            wave(Wave.GG, player, 1, 2, 2000, 6000);
        }
    }

    public static Wave parseWave(String value) {
        try {
            return Wave.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
