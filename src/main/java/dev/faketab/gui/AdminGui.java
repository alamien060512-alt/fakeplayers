package dev.faketab.gui;

import com.destroystokyo.paper.profile.ProfileProperty;
import dev.faketab.FakeTabPlugin;
import dev.faketab.ai.AiSettings;
import dev.faketab.chat.ChatService;
import dev.faketab.model.FakeProfile;
import dev.faketab.profile.ActiveFake;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

/** 54 slots: four rows of heads, a navigation row and a control row. */
public final class AdminGui implements Listener {
    private static final int PER_PAGE = 36;
    private static final int PREVIOUS = 36, SUMMARY = 40, NEXT = 44;
    private static final int GENERATE = 45, CONNECT_ALL = 46, DISCONNECT_ALL = 47, AUTOSCALE = 48,
            SCHEDULER = 49, AI_MODE = 50, WAVE = 51, RELOAD = 53;
    private static final int[] AUTOSCALE_STEPS = {0, 10, 20, 30, 50, 75, 100};

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private int page;
        private final List<String> slots = new ArrayList<>();

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final FakeTabPlugin plugin;

    public AdminGui(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player) {
        player.getScheduler().run(plugin, task -> {
            Holder holder = new Holder();
            holder.inventory = Bukkit.createInventory(holder, 54, mini("<dark_gray>FakeTab Admin"));
            render(holder);
            player.openInventory(holder.inventory);
        }, null);
    }

    private static Component mini(String text) {
        return MiniMessage.miniMessage().deserialize(text).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(meta -> {
            meta.displayName(mini(name));
            meta.lore(java.util.Arrays.stream(lore).map(AdminGui::mini).toList());
        });
        return stack;
    }

    private ItemStack head(FakeProfile p) {
        ActiveFake online = plugin.fakes().online(p.name()).orElse(null);
        ItemStack stack = item(Material.PLAYER_HEAD, (online != null ? "<green>" : "<gray>") + p.name(),
                online != null ? "<green>online" : "<red>offline",
                "<gray>group: <white>" + MiniMessage.miniMessage().escapeTags(p.group()),
                "<gray>ping: <white>" + (online != null ? online.ping() : p.basePing()) + "ms",
                "<gray>persona: <white>" + p.persona().key(),
                "<gray>mood: <white>" + p.mood().key(),
                "",
                "<yellow>Left-click <gray>toggle online",
                "<yellow>Right-click <gray>send a chat message");
        plugin.skins().cached(p.skinOwner()).ifPresent(skin -> stack.editMeta(SkullMeta.class, meta -> {
            var profile = Bukkit.createProfile(p.uuid(), p.name());
            profile.setProperty(new ProfileProperty("textures", skin.value(), skin.signature()));
            meta.setPlayerProfile(profile);
        }));
        return stack;
    }

    private void render(Holder holder) {
        Inventory inv = holder.inventory;
        inv.clear();
        holder.slots.clear();
        List<FakeProfile> profiles = plugin.fakes().sortedProfiles();
        int pages = Math.max(1, (profiles.size() + PER_PAGE - 1) / PER_PAGE);
        holder.page = Math.clamp(holder.page, 0, pages - 1);
        for (int i = holder.page * PER_PAGE; i < Math.min(profiles.size(), (holder.page + 1) * PER_PAGE); i++) {
            holder.slots.add(profiles.get(i).name());
            inv.setItem(holder.slots.size() - 1, head(profiles.get(i)));
        }
        var settings = plugin.settings();
        for (int slot = 36; slot < 45; slot++) inv.setItem(slot, item(Material.GRAY_STAINED_GLASS_PANE, " "));
        if (holder.page > 0) inv.setItem(PREVIOUS, item(Material.ARROW, "<white>Previous page"));
        if (holder.page < pages - 1) inv.setItem(NEXT, item(Material.ARROW, "<white>Next page"));
        inv.setItem(SUMMARY, item(Material.BOOK, "<white>Page " + (holder.page + 1) + "/" + pages,
                "<gray>online: <white>" + plugin.fakes().activeCount() + "/" + profiles.size(),
                "<gray>target: <white>" + plugin.scheduler().target()));
        inv.setItem(GENERATE, item(Material.EMERALD, "<green>[+] Auto-Generate 10",
                "<gray>theme: " + settings.defaultTheme().name().toLowerCase(java.util.Locale.ROOT)));
        inv.setItem(CONNECT_ALL, item(Material.LIME_DYE, "<green>Connect All"));
        inv.setItem(DISCONNECT_ALL, item(Material.RED_DYE, "<red>Disconnect All"));
        inv.setItem(AUTOSCALE, item(Material.COMPARATOR, "<gold>Cycle Auto-Scale",
                "<gray>floor: <white>" + (settings.autoscaleTarget() == 0 ? "off" : settings.autoscaleTarget())));
        inv.setItem(SCHEDULER, item(Material.CLOCK, "<gold>Toggle Scheduler",
                "<gray>now: <white>" + (settings.scheduleEnabled() ? plugin.scheduler().currentPhase().title() : "off")));
        inv.setItem(AI_MODE, item(Material.REDSTONE_TORCH, "<aqua>Cycle AI Mode",
                "<gray>mode: <white>" + settings.ai().mode(),
                "<gray>active: <white>" + plugin.ai().activeBackend()));
        inv.setItem(WAVE, item(Material.BELL, "<yellow>Trigger Chat Wave"));
        inv.setItem(RELOAD, item(Material.REPEATER, "<white>Reload Configs"));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !player.hasPermission("faketab.admin")) return;
        if (event.getClickedInventory() != holder.inventory) return;
        int slot = event.getSlot();
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT) return;
        plugin.runGlobal(() -> {
            act(holder, slot, click == ClickType.RIGHT);
            player.getScheduler().runDelayed(plugin, task -> {
                if (player.getOpenInventory().getTopInventory() == holder.inventory) render(holder);
            }, null, 2L);
        });
    }

    private void act(Holder holder, int slot, boolean right) {
        var fakes = plugin.fakes();
        var scheduler = plugin.scheduler();
        if (slot < PER_PAGE) {
            if (slot >= holder.slots.size()) return;
            String name = holder.slots.get(slot);
            if (right) plugin.chat().chatNow(name);
            else if (fakes.online(name).isPresent()) scheduler.disconnectManually(name, true);
            else scheduler.connectManually(name, true);
            return;
        }
        var settings = plugin.settings();
        switch (slot) {
            case PREVIOUS -> holder.page--;
            case NEXT -> holder.page++;
            case GENERATE -> fakes.generate(10, settings.defaultTheme()).forEach(fakes::requestSkin);
            case CONNECT_ALL -> fakes.sortedProfiles().forEach(p -> scheduler.connectManually(p.name(), false));
            case DISCONNECT_ALL -> fakes.sortedProfiles().forEach(p -> scheduler.disconnectManually(p.name(), false));
            case AUTOSCALE -> {
                int next = 0;
                for (int step : AUTOSCALE_STEPS) {
                    if (step > settings.autoscaleTarget()) {
                        next = step;
                        break;
                    }
                }
                plugin.setOption("autoscale.target", next);
            }
            case SCHEDULER -> plugin.setOption("schedule.enabled", !settings.scheduleEnabled());
            case AI_MODE -> {
                AiSettings.Mode[] modes = AiSettings.Mode.values();
                plugin.setOption("ai.mode", modes[(settings.ai().mode().ordinal() + 1) % modes.length].name());
            }
            case WAVE -> plugin.chat().wave(dev.faketab.model.Enums.random(ChatService.Wave.class));
            case RELOAD -> plugin.reload();
            default -> {
            }
        }
    }
}
