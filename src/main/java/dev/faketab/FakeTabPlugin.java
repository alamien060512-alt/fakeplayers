package dev.faketab;

import dev.faketab.ai.AiService;
import dev.faketab.chat.ChatService;
import dev.faketab.chat.Messages;
import dev.faketab.chat.SimulationService;
import dev.faketab.command.FakeTabCommand;
import dev.faketab.command.InterceptListener;
import dev.faketab.gui.AdminGui;
import dev.faketab.hook.EconomyHook;
import dev.faketab.hook.LuckPermsRankProvider;
import dev.faketab.hook.PapiHook;
import dev.faketab.hook.RankProvider;
import dev.faketab.profile.FakeManager;
import dev.faketab.profile.ProfileStore;
import dev.faketab.schedule.ActivityScheduler;
import dev.faketab.skin.SkinService;
import dev.faketab.tab.TabService;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;

public final class FakeTabPlugin extends JavaPlugin {
    private volatile Settings settings;
    private volatile Messages messages;
    private AiService ai;
    private SkinService skins;
    private RankProvider ranks;
    private EconomyHook economy;
    private TabService tab;
    private FakeManager fakes;
    private ActivityScheduler scheduler;
    private ChatService chat;
    private SimulationService simulation;
    private AdminGui gui;
    private PlayerListener playerListener;
    private PapiHook papi;
    private long seconds;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        settings = Settings.from(getConfig());
        messages = loadMessages();

        ai = new AiService(getDataFolder().toPath(), getLogger());
        skins = new SkinService(getDataFolder().toPath().resolve("skins-cache.json"), ai.http(), getLogger());
        ranks = createRankProvider();
        if (Bukkit.getPluginManager().isPluginEnabled("Vault")) economy = new EconomyHook();
        tab = new TabService(this);
        fakes = new FakeManager(this, new ProfileStore(getDataFolder().toPath().resolve("players.yml"), getLogger()));
        scheduler = new ActivityScheduler(this);
        chat = new ChatService(this);
        simulation = new SimulationService(this);
        gui = new AdminGui(this);

        ai.configure(settings.ai(), messages.contextualEngine());

        playerListener = new PlayerListener(this);
        var plugins = Bukkit.getPluginManager();
        plugins.registerEvents(playerListener, this);
        plugins.registerEvents(new InterceptListener(this), this);
        plugins.registerEvents(gui, this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> event.registrar()
                .register("faketab", "Manage fake players", List.of("ft"), new FakeTabCommand(this)));
        if (plugins.isPluginEnabled("PlaceholderAPI")) {
            papi = new PapiHook(this);
            papi.register();
        }

        // Everything that reads server player lists starts on the first tick.
        runGlobal(() -> {
            fakes.load();
            if (fakes.profiles().isEmpty() && settings.initialCount() > 0) {
                fakes.generate(settings.initialCount(), settings.defaultTheme());
                getLogger().info("Generated " + fakes.profiles().size() + " fake player profiles.");
            }
            fakes.profiles().forEach(fakes::requestSkin);
        });
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(this, task -> tick(), 20L, 20L);
    }

    private void tick() {
        seconds++;
        scheduler.tick();
        chat.tick();
        simulation.tick();
        if (seconds % settings.syncSeconds() == 0) {
            fakes.fluctuatePings();
            for (var player : Bukkit.getOnlinePlayers()) {
                player.getScheduler().run(this, t -> playerListener.sendHeader(player), null);
            }
        }
        if (seconds % 10 == 0) fakes.saveAsyncIfDirty();
    }

    @Override
    public void onDisable() {
        Bukkit.getGlobalRegionScheduler().cancelTasks(this);
        Bukkit.getAsyncScheduler().cancelTasks(this);
        if (papi != null) papi.unregister();
        if (fakes != null) {
            try {
                tab.remove(fakes.activeFakes());
            } catch (RuntimeException e) {
                getLogger().log(Level.FINE, "Could not remove TAB entries", e);
            }
            // An empty registry means load() never ran; don't overwrite players.yml with nothing.
            if (!fakes.profiles().isEmpty()) fakes.saveNow();
        }
        if (skins != null) skins.close();
        if (ai != null) ai.close();
    }

    public void reload() {
        fakes.saveIfDirty(); // unchanged files are left alone so hand edits are picked up
        reloadConfig();
        settings = Settings.from(getConfig());
        messages = loadMessages();
        ai.configure(settings.ai(), messages.contextualEngine());
        fakes.load();
        fakes.profiles().forEach(fakes::requestSkin);
        fakes.activeFakes().forEach(tab::updateDisplayName);
        scheduler.nudge();
    }

    /** Changes one config value, saves it and applies it. */
    public void setOption(String path, Object value) {
        getConfig().set(path, value);
        saveConfig();
        settings = Settings.from(getConfig());
        if (path.startsWith("ai.")) ai.configure(settings.ai(), ai.contextual());
        scheduler.nudge();
    }

    private Messages loadMessages() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(getResource("messages.yml")), StandardCharsets.UTF_8)) {
            yaml.setDefaults(YamlConfiguration.loadConfiguration(reader));
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Could not read bundled messages", e);
        }
        return new Messages(yaml);
    }

    private RankProvider createRankProvider() {
        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            return new LuckPermsRankProvider(this::settings);
        }
        return new RankProvider(this::settings);
    }

    /** Runs on the global region thread (the main thread on Paper). No-op once disabled. */
    public void runGlobal(Runnable task) {
        if (isEnabled()) Bukkit.getGlobalRegionScheduler().execute(this, task);
    }

    public void runGlobalLater(long millis, Runnable task) {
        if (isEnabled()) {
            Bukkit.getGlobalRegionScheduler().runDelayed(this, t -> task.run(), Math.max(1, millis / 50));
        }
    }

    public Settings settings() { return settings; }
    public Messages messages() { return messages; }
    public AiService ai() { return ai; }
    public SkinService skins() { return skins; }
    public RankProvider ranks() { return ranks; }
    public EconomyHook economy() { return economy; }
    public TabService tab() { return tab; }
    public FakeManager fakes() { return fakes; }
    public ActivityScheduler scheduler() { return scheduler; }
    public ChatService chat() { return chat; }
    public SimulationService simulation() { return simulation; }
    public AdminGui gui() { return gui; }
}
