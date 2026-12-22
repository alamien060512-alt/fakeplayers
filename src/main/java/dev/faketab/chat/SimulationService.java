package dev.faketab.chat;

import dev.faketab.FakeTabPlugin;
import dev.faketab.model.Enums;
import dev.faketab.profile.ActiveFake;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Fake deaths, advancements, duels and payments between online fakes only. */
public final class SimulationService {
    public enum Event { DEATH, ADVANCEMENT, DUEL, PAY }

    private final FakeTabPlugin plugin;
    private long nextAt;

    public SimulationService(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    public void tick() {
        var s = plugin.settings();
        long now = System.currentTimeMillis();
        if (now < nextAt) return;
        boolean first = nextAt == 0;
        nextAt = now + s.simulation().random() * 1000L;
        if (first || !s.simulationEnabled() || Bukkit.getOnlinePlayers().isEmpty()) return;
        run(Enums.random(Event.class));
    }

    /** @return false when too few fakes are online for the event */
    public boolean run(Event event) {
        List<ActiveFake> bots = new ArrayList<>(plugin.fakes().activeFakes());
        Collections.shuffle(bots);
        boolean needsTwo = event == Event.DUEL || event == Event.PAY;
        if (bots.size() < (needsTwo ? 2 : 1)) return false;
        String first = bots.get(0).profile().name();
        String second = bots.size() > 1 ? bots.get(1).profile().name() : "Zombie";
        Messages messages = plugin.messages();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        var server = Bukkit.getServer();
        switch (event) {
            case DEATH -> {
                String line = messages.random("deaths", "<player> died")
                        .replace("<player>", first).replace("<killer>", second);
                server.sendMessage(messages.format("format.death", Placeholder.unparsed("message", line)));
                plugin.chat().onDeath(first);
            }
            case ADVANCEMENT -> {
                server.sendMessage(messages.format("format.advancement",
                        Placeholder.unparsed("name", first),
                        Placeholder.unparsed("advancement", messages.random("advancements", "Stone Age"))));
                plugin.chat().onAdvancement(first);
            }
            case DUEL -> server.sendMessage(messages.format("format.duel",
                    Placeholder.unparsed("winner", first), Placeholder.unparsed("loser", second),
                    Placeholder.unparsed("hearts", String.valueOf(random.nextInt(1, 8)))));
            case PAY -> {
                var from = bots.get(0).profile();
                var to = bots.get(1).profile();
                double amount = Math.floor(Math.min(from.balance(), random.nextInt(10, 500)));
                if (amount <= 0) return false;
                from.balance(from.balance() - amount);
                to.balance(to.balance() + amount);
                plugin.fakes().markDirty();
                server.sendMessage(messages.format("format.pay",
                        Placeholder.unparsed("from", first), Placeholder.unparsed("to", second),
                        Placeholder.unparsed("amount", String.format("%,.0f", amount))));
            }
        }
        return true;
    }
}
