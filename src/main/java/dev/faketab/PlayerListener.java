package dev.faketab;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import io.papermc.paper.advancement.AdvancementDisplay;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PlayerListener implements Listener {
    private final FakeTabPlugin plugin;

    PlayerListener(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    /** A real player always wins a name clash. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        String name = event.getName();
        if (plugin.fakes().profile(name).isPresent()) {
            plugin.runGlobal(() -> {
                if (plugin.fakes().remove(name)) {
                    plugin.getLogger().info("Removed fake player " + name + ": a real player uses that name.");
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        boolean newcomer = !player.hasPlayedBefore();
        String name = player.getName();
        player.getScheduler().runDelayed(plugin, task -> {
            plugin.tab().sendAll(player, plugin.fakes().activeFakes());
            sendHeader(player);
        }, null, 10L);
        plugin.runGlobal(() -> {
            plugin.fakes().realCount(Bukkit.getOnlinePlayers().size());
            plugin.scheduler().nudge();
            if (newcomer) plugin.chat().welcome(name);
        });
    }

    void sendHeader(Player player) {
        Settings s = plugin.settings();
        if (s.tabHeader().isEmpty() && s.tabFooter().isEmpty()) return;
        var online = Placeholder.unparsed("online",
                String.valueOf(plugin.fakes().activeCount() + Bukkit.getOnlinePlayers().size()));
        player.sendPlayerListHeaderAndFooter(
                MiniMessage.miniMessage().deserialize(s.tabHeader(), online),
                MiniMessage.miniMessage().deserialize(s.tabFooter(), online));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        var id = event.getPlayer().getUniqueId();
        plugin.runGlobal(() -> { // next tick, so the online count no longer includes them
            plugin.fakes().realCount(Bukkit.getOnlinePlayers().size());
            plugin.chat().forget(id);
            plugin.scheduler().nudge();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        // Skip messages aimed at a subset of players (staff chat, channel plugins).
        // (A few missing viewers is normal: that is how /ignore plugins work.)
        long readers = event.viewers().stream().filter(Player.class::isInstance).count();
        if (readers * 2 < Bukkit.getOnlinePlayers().size()) return;
        String name = event.getPlayer().getName();
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        plugin.runGlobal(() -> plugin.chat().onRealChat(name, text));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (event.deathMessage() == null) return;
        String name = event.getPlayer().getName();
        plugin.runGlobal(() -> plugin.chat().onDeath(name));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        AdvancementDisplay display = event.getAdvancement().getDisplay();
        if (display == null || !display.doesAnnounceToChat()) return;
        String name = event.getPlayer().getName();
        plugin.runGlobal(() -> plugin.chat().onAdvancement(name));
    }

    @EventHandler
    public void onPing(PaperServerListPingEvent event) {
        Settings s = plugin.settings();
        var fakes = plugin.fakes();
        if (fakes.activeCount() == 0) return;
        if (s.spoofCount()) {
            event.setNumPlayers(event.getNumPlayers() + fakes.activeCount());
        }
        if (s.spoofHover() && !event.shouldHidePlayers()) {
            var listed = event.getListedPlayers();
            List<PaperServerListPingEvent.ListedPlayerInfo> extra = new ArrayList<>();
            fakes.activeFakes().forEach(f -> extra.add(
                    new PaperServerListPingEvent.ListedPlayerInfo(f.profile().name(), f.profile().uuid())));
            Collections.shuffle(extra);
            int room = Math.max(0, s.maxHover() - listed.size());
            listed.addAll(extra.subList(0, Math.min(room, extra.size())));
        }
    }
}
