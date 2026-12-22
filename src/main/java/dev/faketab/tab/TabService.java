package dev.faketab.tab;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate.Action;
import dev.faketab.FakeTabPlugin;
import dev.faketab.profile.ActiveFake;
import dev.faketab.skin.Skin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Supplier;

/** Writes fake TAB entries straight to clients; no server-side entities exist. */
public final class TabService {
    private final FakeTabPlugin plugin;

    public TabService(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    private WrapperPlayServerPlayerInfoUpdate.PlayerInfo info(ActiveFake fake) {
        var profile = fake.profile();
        List<TextureProperty> textures = new ArrayList<>();
        plugin.skins().cached(profile.skinOwner()).ifPresent((Skin skin) ->
                textures.add(new TextureProperty("textures", skin.value(), skin.signature())));
        var decoration = plugin.ranks().decoration(profile.group());
        Component displayName = MiniMessage.miniMessage().deserialize(plugin.settings().tabFormat(),
                Placeholder.component("prefix", decoration.prefix()),
                Placeholder.unparsed("name", profile.name()),
                Placeholder.component("suffix", decoration.suffix()));
        return new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(
                new UserProfile(profile.uuid(), profile.name(), textures),
                true, fake.ping(), GameMode.SURVIVAL, displayName, null, 0, true);
    }

    private Supplier<PacketWrapper<?>> addPacket(Collection<ActiveFake> fakes) {
        var entries = fakes.stream().map(this::info).toList();
        // A wrapper is consumed when written, so build one per recipient.
        return () -> new WrapperPlayServerPlayerInfoUpdate(EnumSet.of(Action.ADD_PLAYER, Action.UPDATE_LISTED,
                Action.UPDATE_LATENCY, Action.UPDATE_GAME_MODE, Action.UPDATE_DISPLAY_NAME, Action.UPDATE_HAT), entries);
    }

    public void add(ActiveFake fake) {
        broadcast(addPacket(List.of(fake)));
    }

    public void sendAll(Player viewer, Collection<ActiveFake> fakes) {
        if (!fakes.isEmpty()) send(viewer, addPacket(fakes).get());
    }

    public void remove(Collection<ActiveFake> fakes) {
        if (fakes.isEmpty()) return;
        var ids = fakes.stream().map(f -> f.profile().uuid()).toList();
        broadcast(() -> new WrapperPlayServerPlayerInfoRemove(ids));
    }

    /** Re-adds an entry after its skin changed; clients ignore profile changes on existing entries. */
    public void refresh(ActiveFake fake) {
        remove(List.of(fake));
        add(fake);
    }

    public void updateLatency(Collection<ActiveFake> fakes) {
        if (fakes.isEmpty()) return;
        var entries = fakes.stream().map(this::info).toList();
        broadcast(() -> new WrapperPlayServerPlayerInfoUpdate(EnumSet.of(Action.UPDATE_LATENCY), entries));
    }

    public void updateDisplayName(ActiveFake fake) {
        var entry = info(fake);
        broadcast(() -> new WrapperPlayServerPlayerInfoUpdate(EnumSet.of(Action.UPDATE_DISPLAY_NAME), entry));
    }

    private void broadcast(Supplier<PacketWrapper<?>> packet) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            send(player, packet.get());
        }
    }

    private void send(Player player, PacketWrapper<?> packet) {
        PacketEvents.getAPI().getPlayerManager().sendPacket(player, packet);
    }
}
