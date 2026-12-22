package dev.faketab.command;

import dev.faketab.FakeTabPlugin;
import dev.faketab.ai.AiSettings;
import dev.faketab.ai.ChatRequest;
import dev.faketab.chat.ChatService;
import dev.faketab.chat.SimulationService;
import dev.faketab.model.Enums;
import dev.faketab.model.FakeProfile;
import dev.faketab.model.Mood;
import dev.faketab.model.Persona;
import dev.faketab.model.Theme;
import dev.faketab.profile.ActiveFake;
import dev.faketab.schedule.ActivityScheduler;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;

/** /faketab. Execution hops to the global region thread. */
public final class FakeTabCommand implements BasicCommand {
    private static final List<String> SUBCOMMANDS = List.of("gui", "autogen", "add", "remove", "clear", "toggle",
            "batch-toggle", "autoscale", "schedule", "ai", "wave", "simulate", "say", "dm", "chatnow", "setskin",
            "randomskin", "setping", "setgroup", "setpersona", "setmood", "info", "list", "stats", "reload");

    private final FakeTabPlugin plugin;

    public FakeTabCommand(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String permission() {
        return "faketab.admin";
    }

    @Override
    public void execute(CommandSourceStack stack, String[] args) {
        CommandSender sender = stack.getSender();
        String[] copy = args.clone();
        plugin.runGlobal(() -> run(sender, copy));
    }

    private static void ok(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text, NamedTextColor.GREEN));
    }

    private static void info(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text, NamedTextColor.GRAY));
    }

    private static void fail(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text, NamedTextColor.RED));
    }

    private static OptionalInt number(String text) {
        try {
            return OptionalInt.of(Integer.parseInt(text));
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    private static String rest(String[] args, int from) {
        return String.join(" ", List.of(args).subList(from, args.length));
    }

    private void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        var fakes = plugin.fakes();
        var scheduler = plugin.scheduler();
        switch (sub) {
            case "gui" -> {
                if (sender instanceof Player player) plugin.gui().open(player);
                else fail(sender, "Only players can open the GUI.");
            }
            case "autogen" -> {
                OptionalInt count = args.length > 1 ? number(args[1]) : OptionalInt.empty();
                if (count.isEmpty() || count.getAsInt() < 1 || count.getAsInt() > 500) {
                    fail(sender, "Usage: /faketab autogen <1-500> [global|pvp|casual]");
                    return;
                }
                Theme theme = args.length > 2 ? Theme.parse(args[2], null) : plugin.settings().defaultTheme();
                if (theme == null) {
                    fail(sender, "Unknown theme.");
                    return;
                }
                List<FakeProfile> created = fakes.generate(count.getAsInt(), theme);
                created.forEach(fakes::requestSkin);
                ok(sender, "Created " + created.size() + " fake players.");
            }
            case "add" -> {
                if (args.length < 2) {
                    fail(sender, "Usage: /faketab add <name> [group] [ping]");
                    return;
                }
                OptionalInt ping = args.length > 3 ? number(args[3]) : OptionalInt.empty();
                if (args.length > 3 && ping.isEmpty()) {
                    fail(sender, "Ping must be a number.");
                    return;
                }
                var error = fakes.add(args[1], args.length > 2 ? args[2] : null,
                        ping.isPresent() ? Math.clamp(ping.getAsInt(), 1, 999) : null);
                if (error.isPresent()) {
                    fail(sender, error.get());
                } else {
                    scheduler.connectManually(args[1], true);
                    ok(sender, "Added " + args[1] + ".");
                }
            }
            case "remove" -> {
                if (args.length > 1 && fakes.remove(args[1])) ok(sender, "Removed " + args[1] + ".");
                else fail(sender, "Usage: /faketab remove <name>");
            }
            case "clear" -> ok(sender, "Removed " + fakes.clear() + " fake players.");
            case "toggle" -> withProfile(sender, args, 2, "toggle <name>", p -> {
                if (fakes.online(p.name()).isPresent()) {
                    scheduler.disconnectManually(p.name(), true);
                    ok(sender, p.name() + " is now offline.");
                } else {
                    scheduler.connectManually(p.name(), true);
                    ok(sender, p.name() + " is now online.");
                }
            });
            case "batch-toggle" -> batchToggle(sender, args);
            case "autoscale" -> {
                if (args.length > 1 && args[1].equalsIgnoreCase("off")) {
                    plugin.setOption("autoscale.target", 0);
                    ok(sender, "Auto-scale off.");
                    return;
                }
                OptionalInt target = args.length > 1 ? number(args[1]) : OptionalInt.empty();
                if (target.isEmpty() || target.getAsInt() < 0 || target.getAsInt() > 1000) {
                    fail(sender, "Usage: /faketab autoscale <0-1000|off>");
                    return;
                }
                plugin.setOption("autoscale.target", target.getAsInt());
                ok(sender, "Keeping at least " + target.getAsInt() + " players (real + fake).");
            }
            case "schedule" -> schedule(sender, args);
            case "ai" -> ai(sender, args);
            case "wave" -> {
                ChatService.Wave wave = args.length > 1 ? ChatService.parseWave(args[1]) : Enums.random(ChatService.Wave.class);
                if (wave == null) fail(sender, "Usage: /faketab wave [gg|welcome|hype|f]");
                else ok(sender, "Wave from " + plugin.chat().wave(wave) + " fake players.");
            }
            case "simulate" -> {
                var event = args.length > 1 ? Enums.parse(SimulationService.Event.class, args[1])
                        : java.util.Optional.<SimulationService.Event>empty();
                if (event.isEmpty()) fail(sender, "Usage: /faketab simulate <death|advancement|duel|pay>");
                else if (!plugin.simulation().run(event.get())) fail(sender, "Not enough fake players online.");
            }
            case "say" -> {
                if (args.length < 3) fail(sender, "Usage: /faketab say <name> <message>");
                else if (!plugin.chat().say(args[1], rest(args, 2))) fail(sender, "That fake player is not online.");
            }
            case "dm" -> {
                if (args.length < 4) {
                    fail(sender, "Usage: /faketab dm <fake> <real> <message>");
                    return;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                var fake = fakes.online(args[1]);
                if (target == null || fake.isEmpty()
                        || !plugin.chat().deliver(target.getUniqueId(), fake.get().profile().name(), rest(args, 3))) {
                    fail(sender, "Both players must be online.");
                } else {
                    ok(sender, "Sent.");
                }
            }
            case "chatnow" -> {
                if (!plugin.chat().chatNow(args.length > 1 ? args[1] : null)) fail(sender, "No such fake player online.");
                else ok(sender, "Typing...");
            }
            case "setskin" -> withProfile(sender, args, 3, "setskin <name> <skinOwner>", p -> {
                if (!args[2].matches("[A-Za-z0-9_]{2,16}|[0-9a-fA-F-]{32,36}")) {
                    fail(sender, "Give a username or UUID.");
                    return;
                }
                fakes.setSkin(p, args[2]);
                ok(sender, "Skin of " + p.name() + " set to " + args[2] + ".");
            });
            case "randomskin" -> withProfile(sender, args, 2, "randomskin <name>", p -> {
                List<String> pool = plugin.settings().skinPool();
                if (pool.isEmpty()) {
                    fail(sender, "skins.fallback-pool is empty.");
                    return;
                }
                String owner = pool.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(pool.size()));
                fakes.setSkin(p, owner);
                ok(sender, "Skin of " + p.name() + " set to " + owner + ".");
            });
            case "setping" -> withProfile(sender, args, 3, "setping <name> <ping>", p -> {
                OptionalInt ping = number(args[2]);
                if (ping.isEmpty()) {
                    fail(sender, "Ping must be a number.");
                    return;
                }
                p.basePing(Math.clamp(ping.getAsInt(), 1, 999));
                fakes.online(p.name()).ifPresent(f -> f.ping(p.basePing()));
                changed(p);
                ok(sender, "Ping set.");
            });
            case "setgroup" -> withProfile(sender, args, 3, "setgroup <name> <group>", p -> {
                p.group(args[2]);
                changed(p);
                ok(sender, "Group set.");
            });
            case "setpersona" -> withProfile(sender, args, 3, "setpersona <name> <persona>", p ->
                    Enums.parse(Persona.class, args[2]).ifPresentOrElse(v -> {
                        p.persona(v);
                        changed(p);
                        ok(sender, "Persona set.");
                    }, () -> fail(sender, "Personas: " + String.join(", ", Enums.names(Persona.class)))));
            case "setmood" -> withProfile(sender, args, 3, "setmood <name> <mood>", p ->
                    Enums.parse(Mood.class, args[2]).ifPresentOrElse(v -> {
                        p.mood(v);
                        changed(p);
                        ok(sender, "Mood set.");
                    }, () -> fail(sender, "Moods: " + String.join(", ", Enums.names(Mood.class)))));
            case "info" -> withProfile(sender, args, 2, "info <name>", p -> {
                ActiveFake online = fakes.online(p.name()).orElse(null);
                info(sender, p.name() + " (" + (online != null ? "online" : "offline") + ")");
                info(sender, "uuid " + p.uuid());
                info(sender, "group " + p.group() + ", ping " + (online != null ? online.ping() : p.basePing())
                        + " (base " + p.basePing() + "), skin " + p.skinOwner());
                info(sender, "persona " + p.persona().key() + ", mood " + p.mood().key()
                        + ", balance " + String.format("%,.2f", p.balance()));
            });
            case "list" -> {
                info(sender, "Online (" + fakes.activeCount() + "): " + String.join(", ", fakes.activeNames()));
                info(sender, "Offline: " + String.join(", ", fakes.sortedProfiles().stream()
                        .map(FakeProfile::name).filter(n -> fakes.online(n).isEmpty()).toList()));
            }
            case "stats" -> {
                var s = plugin.settings();
                info(sender, "Real " + Bukkit.getOnlinePlayers().size() + ", fake " + fakes.activeCount()
                        + " of " + fakes.profiles().size() + " profiles, target " + scheduler.target());
                info(sender, "Schedule " + scheduler.label() + ", auto-scale "
                        + (s.autoscaleTarget() == 0 ? "off" : s.autoscaleTarget()));
                info(sender, "AI " + s.ai().mode() + " -> " + plugin.ai().activeBackend());
            }
            case "reload" -> {
                plugin.reload();
                ok(sender, "Reloaded.");
            }
            default -> info(sender, "/faketab " + String.join(" | ", SUBCOMMANDS));
        }
    }

    private void changed(FakeProfile p) {
        plugin.fakes().markDirty();
        plugin.fakes().online(p.name()).ifPresent(f -> {
            plugin.tab().updateDisplayName(f);
            plugin.tab().updateLatency(List.of(f));
        });
    }

    private void withProfile(CommandSender sender, String[] args, int required, String usage,
                             java.util.function.Consumer<FakeProfile> action) {
        if (args.length < required) {
            fail(sender, "Usage: /faketab " + usage);
            return;
        }
        plugin.fakes().profile(args[1]).ifPresentOrElse(action, () -> fail(sender, "No fake player named " + args[1] + "."));
    }

    private void batchToggle(CommandSender sender, String[] args) {
        String mode = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!List.of("online", "offline", "all").contains(mode)) {
            fail(sender, "Usage: /faketab batch-toggle <online|offline|all>");
            return;
        }
        var fakes = plugin.fakes();
        int count = 0;
        // online = connect everyone, offline = disconnect everyone, all = flip each one.
        for (FakeProfile p : fakes.sortedProfiles()) {
            boolean connect = mode.equals("online") || mode.equals("all") && fakes.online(p.name()).isEmpty();
            if (connect) plugin.scheduler().connectManually(p.name(), false);
            else plugin.scheduler().disconnectManually(p.name(), false);
            count++;
        }
        ok(sender, "Updated " + count + " fake players.");
    }

    private void schedule(CommandSender sender, String[] args) {
        var scheduler = plugin.scheduler();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (action) {
            case "status" -> info(sender, plugin.settings().scheduleEnabled()
                    ? "Scheduler on: " + scheduler.currentPhase().title() + " at " + scheduler.percent() + "%, target "
                    + scheduler.target() + ", override " + scheduler.override()
                    : "Scheduler off.");
            case "toggle" -> {
                boolean enabled = !plugin.settings().scheduleEnabled();
                plugin.setOption("schedule.enabled", enabled);
                ok(sender, "Scheduler " + (enabled ? "on." : "off."));
            }
            case "trigger" -> {
                scheduler.trigger();
                ok(sender, "Target re-rolled; manual holds cleared.");
            }
            case "peak", "chill", "auto" -> {
                scheduler.override(ActivityScheduler.Phasing.valueOf(action.toUpperCase(Locale.ROOT)));
                ok(sender, "Schedule override: " + action + ".");
            }
            default -> fail(sender, "Usage: /faketab schedule <status|toggle|trigger|peak|chill|auto>");
        }
    }

    private void ai(CommandSender sender, String[] args) {
        var ai = plugin.ai();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (action) {
            case "status" -> {
                info(sender, "Mode " + plugin.settings().ai().mode() + ", active backend " + ai.activeBackend());
                info(sender, "Cloud key " + (plugin.settings().ai().hasKey() ? "configured" : "not set"));
                info(sender, "Local model: " + ai.local().state() + " (" + ai.local().detail() + ")");
                info(sender, "Since startup: " + plugin.chat().playerMessages() + " player messages seen, "
                        + ai.aiLines() + " AI replies, " + ai.builtInLines() + " built-in replies");
            }
            case "mode" -> {
                var mode = args.length > 2 ? Enums.parse(AiSettings.Mode.class, args[2])
                        : java.util.Optional.<AiSettings.Mode>empty();
                mode.ifPresentOrElse(m -> {
                    plugin.setOption("ai.mode", m.name());
                    ok(sender, "AI mode " + m + ".");
                }, () -> fail(sender, "Usage: /faketab ai mode <auto|local|cloud|offline>"));
            }
            case "download" -> {
                ai.download();
                ok(sender, "Local model: " + ai.local().state() + " (see console)");
            }
            case "test" -> {
                if (args.length < 3) {
                    fail(sender, "Usage: /faketab ai test <prompt>");
                    return;
                }
                var request = new ChatRequest("TestBot", Persona.CASUAL, Mood.FRIENDLY, sender.getName(), rest(args, 2),
                        List.of(), plugin.fakes().activeNames(), plugin.settings().serverName(),
                        plugin.settings().gamemode(), false);
                info(sender, "Thinking with " + ai.activeBackend() + "...");
                long start = System.currentTimeMillis();
                ai.generate(request).thenAccept(reply -> info(sender, "[" + reply.backend() + ", "
                        + (System.currentTimeMillis() - start) + " ms] " + reply.text()));
            }
            default -> fail(sender, "Usage: /faketab ai <status|mode|download|test>");
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack stack, String[] args) {
        if (args.length <= 1) return filter(SUBCOMMANDS, args.length == 0 ? "" : args[0]);
        String sub = args[0].toLowerCase(Locale.ROOT);
        String current = args[args.length - 1];
        List<String> options = new ArrayList<>();
        if (args.length == 2) {
            switch (sub) {
                case "autogen" -> options.addAll(List.of("1", "10", "25", "50"));
                case "remove", "toggle", "setskin", "randomskin", "setping", "setgroup", "setpersona", "setmood", "info" ->
                        plugin.fakes().profiles().forEach(p -> options.add(p.name()));
                case "say", "dm", "chatnow" -> options.addAll(plugin.fakes().activeNames());
                case "batch-toggle" -> options.addAll(List.of("online", "offline", "all"));
                case "autoscale" -> options.addAll(List.of("off", "10", "20", "50"));
                case "schedule" -> options.addAll(List.of("status", "toggle", "trigger", "peak", "chill", "auto"));
                case "ai" -> options.addAll(List.of("status", "mode", "download", "test"));
                case "wave" -> options.addAll(Enums.names(ChatService.Wave.class));
                case "simulate" -> options.addAll(Enums.names(SimulationService.Event.class));
                default -> {
                }
            }
        } else if (args.length == 3) {
            switch (sub) {
                case "autogen" -> options.addAll(Enums.names(Theme.class));
                case "add", "setgroup" -> options.addAll(plugin.settings().ranks().keySet());
                case "setpersona" -> options.addAll(Enums.names(Persona.class));
                case "setmood" -> options.addAll(Enums.names(Mood.class));
                case "setskin" -> options.addAll(plugin.settings().skinPool());
                case "dm" -> Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                case "ai" -> {
                    if (args[1].equalsIgnoreCase("mode")) options.addAll(Enums.names(AiSettings.Mode.class));
                }
                default -> {
                }
            }
        }
        return filter(options, current);
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(lower)).sorted().toList();
    }
}
