package dev.faketab.command;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import dev.faketab.FakeTabPlugin;
import dev.faketab.profile.ActiveFake;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Answers player commands that name an online fake player, so the server never sees them. */
public final class InterceptListener implements Listener {
    private static final Set<String> MESSAGE = Set.of("msg", "tell", "w", "whisper", "m", "pm");
    private static final Set<String> REPLY = Set.of("r", "reply");
    private static final Set<String> OTHER = Set.of("tpa", "tpahere", "seen", "whois", "bal", "balance", "money", "pay");

    private final FakeTabPlugin plugin;

    public InterceptListener(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    private static String label(String token) {
        String label = token.toLowerCase(Locale.ROOT);
        if (label.startsWith("/")) label = label.substring(1);
        return label.substring(label.indexOf(':') + 1);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String[] parts = event.getMessage().strip().split("\\s+");
        String label = label(parts[0]);
        Player player = event.getPlayer();
        if (REPLY.contains(label)) {
            String target = plugin.chat().replyTarget(player.getUniqueId());
            if (parts.length < 2 || target == null || plugin.fakes().online(target).isEmpty()) return;
            event.setCancelled(true);
            String message = String.join(" ", List.of(parts).subList(1, parts.length));
            plugin.runGlobal(() -> plugin.chat().directMessage(player, target, message));
            return;
        }
        if (!MESSAGE.contains(label) && !OTHER.contains(label) || parts.length < 2) return;

        ActiveFake fake = plugin.fakes().online(parts[1]).orElse(null);
        if (fake == null) {
            if (MESSAGE.contains(label)) noteRealConversation(player, parts[1]);
            return;
        }
        // Leave permission errors to the real command.
        Command command = Bukkit.getCommandMap().getCommand(label);
        if (command != null && !command.testPermissionSilent(player)) return;

        String name = fake.profile().name();
        if (MESSAGE.contains(label)) {
            if (parts.length < 3) return;
            event.setCancelled(true);
            String message = String.join(" ", List.of(parts).subList(2, parts.length));
            plugin.runGlobal(() -> plugin.chat().directMessage(player, name, message));
            return;
        }
        if (label.equals("pay") && parts.length < 3) return;
        event.setCancelled(true);
        String amount = parts.length > 2 ? parts[2] : "";
        plugin.runGlobal(() -> handle(player, label, name, amount));
    }

    private void noteRealConversation(Player sender, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) return;
        plugin.chat().forgetReplyTarget(sender.getUniqueId());
        plugin.chat().forgetReplyTarget(target.getUniqueId());
    }

    private void handle(Player player, String label, String botName, String amountText) {
        ActiveFake fake = plugin.fakes().online(botName).orElse(null);
        if (fake == null) return;
        var messages = plugin.messages();
        var name = Placeholder.unparsed("name", botName);
        switch (label) {
            case "tpa", "tpahere" -> {
                player.sendMessage(messages.format("format.tpa-sent", name));
                var id = player.getUniqueId();
                plugin.runGlobalLater(ThreadLocalRandom.current().nextInt(4000, 12000), () -> {
                    Player online = Bukkit.getPlayer(id);
                    if (online != null) online.sendMessage(messages.format("format.tpa-denied", name));
                });
            }
            case "seen" -> {
                Duration time = Duration.ofMillis(System.currentTimeMillis() - fake.connectedAt());
                String text = time.toHours() > 0 ? time.toHours() + "h " + time.toMinutesPart() + "m"
                        : time.toMinutes() + " minutes";
                player.sendMessage(messages.format("format.seen", name, Placeholder.unparsed("time", text)));
            }
            case "whois" -> player.sendMessage(messages.format("format.whois", name,
                    Placeholder.unparsed("group", fake.profile().group()),
                    Placeholder.unparsed("ping", String.valueOf(fake.ping()))));
            case "pay" -> pay(player, fake, amountText);
            default -> player.sendMessage(messages.format("format.balance", name,
                    Placeholder.unparsed("amount", String.format("%,.2f", fake.profile().balance()))));
        }
    }

    private void pay(Player player, ActiveFake fake, String amountText) {
        var messages = plugin.messages();
        var name = Placeholder.unparsed("name", fake.profile().name());
        double amount;
        try {
            amount = Double.parseDouble(amountText.replace(",", ""));
        } catch (NumberFormatException e) {
            amount = -1;
        }
        if (!(amount > 0) || !Double.isFinite(amount)) {
            player.sendMessage(messages.format("format.pay-failed"));
            return;
        }
        if (!plugin.settings().payWithdraws()) {
            player.sendMessage(messages.format("format.pay-refused", name));
            return;
        }
        // Vault calls belong to the payer's region thread.
        double value = amount;
        player.getScheduler().run(plugin, task -> {
            if (plugin.economy() == null || !plugin.economy().withdraw(player, value)) {
                player.sendMessage(messages.format("format.pay-failed"));
                return;
            }
            player.sendMessage(messages.format("format.pay-sent", name,
                    Placeholder.unparsed("amount", String.format("%,.2f", value))));
            plugin.runGlobal(() -> {
                fake.profile().balance(fake.profile().balance() + value);
                plugin.fakes().markDirty();
            });
        }, null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTabComplete(AsyncTabCompleteEvent event) {
        if (!(event.getSender() instanceof Player player)) return;
        String[] parts = event.getBuffer().split(" ", -1);
        if (parts.length != 2 || !parts[0].startsWith("/")) return;
        String label = label(parts[0]);
        if (!MESSAGE.contains(label) && !OTHER.contains(label)) return;
        String prefix = parts[1].toLowerCase(Locale.ROOT);
        List<String> fakes = plugin.fakes().activeNames().stream()
                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        if (fakes.isEmpty()) return;
        // Setting completions replaces the command's own, so include real names too.
        Set<String> all = new LinkedHashSet<>(event.getCompletions());
        Bukkit.getOnlinePlayers().stream().filter(player::canSee).map(Player::getName)
                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix)).forEach(all::add);
        all.addAll(fakes);
        event.setCompletions(new ArrayList<>(all));
        event.setHandled(true);
    }
}
