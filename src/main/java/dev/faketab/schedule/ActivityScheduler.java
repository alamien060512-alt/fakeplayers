package dev.faketab.schedule;

import dev.faketab.FakeTabPlugin;
import dev.faketab.Settings;
import dev.faketab.model.FakeProfile;
import dev.faketab.profile.ActiveFake;
import dev.faketab.profile.FakeManager;
import org.bukkit.Bukkit;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Moves the online population toward its target one join or quit at a time. Global thread only. */
public final class ActivityScheduler {
    public enum Phasing { AUTO, PEAK, CHILL }

    private static final long REJOIN_COOLDOWN = 5 * 60_000L;

    private final FakeTabPlugin plugin;
    private final Map<String, Long> heldOffline = new HashMap<>();
    private final Map<String, Long> heldOnline = new HashMap<>();
    private final Map<String, Long> recentlyLeft = new HashMap<>();

    private Phasing override = Phasing.AUTO;
    private DayPhase rolledPhase;
    private int percent;
    private long rerollAt;
    private long nextActionAt;
    private volatile int target;
    private volatile String label = "off";

    public ActivityScheduler(FakeTabPlugin plugin) {
        this.plugin = plugin;
    }

    public int target() {
        return target;
    }

    public String label() {
        return label;
    }

    public Phasing override() {
        return override;
    }

    public void override(Phasing value) {
        override = value;
        trigger();
    }

    public DayPhase currentPhase() {
        Settings s = plugin.settings();
        return switch (override) {
            case PEAK -> DayPhase.EVENING;
            case CHILL -> DayPhase.NIGHT;
            case AUTO -> DayPhase.at(ZonedDateTime.now(s.zone()).getHour(), s.phases());
        };
    }

    public int percent() {
        return percent;
    }

    /** Re-rolls the target, forgets manual holds and acts on the next tick. */
    public void trigger() {
        rerollAt = 0;
        nextActionAt = 0;
        heldOffline.clear();
        heldOnline.clear();
        recentlyLeft.clear();
    }

    /** Apply a change soon, e.g. after a real player joins or leaves. */
    public void nudge() {
        nextActionAt = Math.min(nextActionAt, System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(1000, 3000));
    }

    /** @param announce false for bulk operations, to keep chat readable */
    public void connectManually(String name, boolean announce) {
        long until = System.currentTimeMillis() + plugin.settings().holdMinutes() * 60_000L;
        heldOffline.remove(name.toLowerCase(Locale.ROOT));
        heldOnline.put(name.toLowerCase(Locale.ROOT), until);
        if (!plugin.fakes().connect(name, announce, until)) {
            plugin.fakes().online(name).ifPresent(f -> f.sessionEnd(until));
        }
    }

    public void disconnectManually(String name, boolean announce) {
        heldOnline.remove(name.toLowerCase(Locale.ROOT));
        heldOffline.put(name.toLowerCase(Locale.ROOT),
                System.currentTimeMillis() + plugin.settings().holdMinutes() * 60_000L);
        plugin.fakes().disconnect(name, announce);
    }

    private int scheduledTarget(long now) {
        Settings s = plugin.settings();
        DayPhase phase = currentPhase();
        if (phase != rolledPhase || now >= rerollAt) {
            DayPhase.Window window = s.phases().get(phase);
            percent = new Settings.Range(window.minPercent(), Math.max(window.minPercent(), window.maxPercent())).random();
            rolledPhase = phase;
            rerollAt = now + s.rerollMinutes() * 60_000L;
        }
        int capacity = s.capacity() > 0 ? s.capacity() : plugin.fakes().profiles().size();
        return (int) Math.round(capacity * percent / 100.0);
    }

    /** Called once per second. */
    public void tick() {
        Settings s = plugin.settings();
        FakeManager fakes = plugin.fakes();
        long now = System.currentTimeMillis();
        heldOffline.values().removeIf(until -> until < now);
        heldOnline.values().removeIf(until -> until < now);
        recentlyLeft.values().removeIf(until -> until < now);

        boolean scheduled = s.scheduleEnabled();
        int floor = s.autoscaleTarget();
        int scheduledTarget = scheduled ? scheduledTarget(now) : -1;
        label = scheduled ? currentPhase().title() : "off";

        int real = Bukkit.getOnlinePlayers().size();
        fakes.realCount(real);
        int maxPlayers = Bukkit.getMaxPlayers();
        int desired = Population.desired(real, fakes.activeCount(), scheduledTarget, floor, maxPlayers);
        target = desired;

        if (floor > 0 && s.autoscaleGenerate()) {
            int needed = Math.min(floor, maxPlayers) - real - fakes.profiles().size();
            if (needed > 0) fakes.generate(Math.min(needed, 10), s.defaultTheme());
        }
        if ((!scheduled && floor <= 0) || now < nextActionAt) return;

        List<ActiveFake> expired = fakes.activeFakes().stream().filter(f -> f.sessionEnd() < now).toList();
        boolean changed = false;
        if (!expired.isEmpty()) {
            leave(pick(expired), now);
            changed = true;
        } else if (fakes.activeCount() < desired) {
            List<FakeProfile> offline = fakes.profiles().stream()
                    .filter(p -> fakes.online(p.name()).isEmpty())
                    .filter(p -> !heldOffline.containsKey(p.name().toLowerCase(Locale.ROOT)))
                    .toList();
            List<FakeProfile> rested = offline.stream()
                    .filter(p -> !recentlyLeft.containsKey(p.name().toLowerCase(Locale.ROOT)))
                    .toList();
            // The auto-scale floor outranks the rejoin cooldown.
            boolean belowFloor = floor > 0 && real + fakes.activeCount() < floor;
            List<FakeProfile> candidates = !rested.isEmpty() || !belowFloor ? rested : offline;
            if (!candidates.isEmpty()) {
                changed = fakes.connect(pick(candidates).name(), true, now + s.session().random() * 60_000L);
            }
        } else if (fakes.activeCount() > desired) {
            List<ActiveFake> removable = fakes.activeFakes().stream()
                    .filter(f -> !heldOnline.containsKey(f.profile().name().toLowerCase(Locale.ROOT)))
                    .toList();
            if (!removable.isEmpty()) {
                leave(pick(removable), now);
                changed = true;
            }
        }
        if (changed) {
            // Catch up quickly when far from the target or below the floor.
            boolean urgent = floor > 0 && real + fakes.activeCount() < floor
                    || Math.abs(desired - fakes.activeCount()) > 8;
            int seconds = urgent ? ThreadLocalRandom.current().nextInt(1, 4) : s.joinDelay().random();
            nextActionAt = now + seconds * 1000L;
        }
    }

    private void leave(ActiveFake fake, long now) {
        String name = fake.profile().name();
        recentlyLeft.put(name.toLowerCase(Locale.ROOT), now + REJOIN_COOLDOWN);
        plugin.fakes().disconnect(name, true);
    }

    private static <T> T pick(List<T> list) {
        return list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }
}
