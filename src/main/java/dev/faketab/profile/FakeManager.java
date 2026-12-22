package dev.faketab.profile;

import dev.faketab.FakeTabPlugin;
import dev.faketab.Settings;
import dev.faketab.model.Enums;
import dev.faketab.model.FakeProfile;
import dev.faketab.model.Mood;
import dev.faketab.model.Persona;
import dev.faketab.model.Theme;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * Registry of profiles and online fakes. Reads are safe from any thread; all mutating methods must
 * run on the global region thread.
 */
public final class FakeManager {
    private final FakeTabPlugin plugin;
    private final ProfileStore store;
    private final NameGenerator generator = new NameGenerator(new java.util.Random());
    private final Map<String, FakeProfile> profiles = new ConcurrentHashMap<>();
    private final Map<String, ActiveFake> active = new ConcurrentHashMap<>();
    private volatile int realCount;
    private boolean dirty;

    public FakeManager(FakeTabPlugin plugin, ProfileStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public void load() {
        profiles.clear();
        store.load().forEach(p -> profiles.put(key(p.name()), p));
        // Drop connections whose profile disappeared, and rebind the rest to the new objects.
        List<ActiveFake> gone = new ArrayList<>();
        for (var entry : active.entrySet()) {
            FakeProfile fresh = profiles.get(entry.getKey());
            if (fresh == null) {
                gone.add(entry.getValue());
                active.remove(entry.getKey());
            } else {
                entry.setValue(new ActiveFake(fresh, entry.getValue().connectedAt(), entry.getValue().sessionEnd()));
            }
        }
        plugin.tab().remove(gone);
    }

    public Collection<FakeProfile> profiles() {
        return profiles.values();
    }

    public List<FakeProfile> sortedProfiles() {
        return profiles.values().stream().sorted(Comparator.comparing(p -> key(p.name()))).toList();
    }

    public Optional<FakeProfile> profile(String name) {
        return Optional.ofNullable(profiles.get(key(name)));
    }

    public Optional<ActiveFake> online(String name) {
        return Optional.ofNullable(active.get(key(name)));
    }

    public Collection<ActiveFake> activeFakes() {
        return active.values();
    }

    public List<String> activeNames() {
        return active.values().stream().map(f -> f.profile().name()).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    public int activeCount() {
        return active.size();
    }

    public int realCount() {
        return realCount;
    }

    public void realCount(int value) {
        realCount = value;
    }

    /**
     * Lower-cased names on the online, whitelist, operator and ban lists. Past visitors are checked
     * through the user cache instead: listing every offline player reads the disk on the main thread.
     */
    private Set<String> listedNames() {
        return java.util.stream.Stream.of(
                        Bukkit.getOnlinePlayers().stream().map(OfflinePlayer.class::cast).toList(),
                        Bukkit.getWhitelistedPlayers(),
                        Bukkit.getOperators(),
                        Bukkit.getBannedPlayers())
                .flatMap(Collection::stream)
                .map(OfflinePlayer::getName)
                .filter(java.util.Objects::nonNull)
                .map(FakeManager::key)
                .collect(Collectors.toSet());
    }

    private static boolean belongsToRealPlayer(String name, Set<String> listed) {
        return listed.contains(key(name)) || Bukkit.getOfflinePlayerIfCached(name) != null;
    }

    private FakeProfile newProfile(String name, String group, int ping) {
        Settings s = plugin.settings();
        return new FakeProfile(UUID.randomUUID(), name, group, ping, name,
                Enums.random(Persona.class), Enums.random(Mood.class), s.startingBalance().random());
    }

    /** @return empty on success, otherwise the reason */
    public Optional<String> add(String name, String group, Integer ping) {
        if (!NameGenerator.isValid(name)) return Optional.of("Names are 2-16 characters of a-z, A-Z, 0-9 and _.");
        if (profiles.containsKey(key(name))) return Optional.of("A fake player with that name already exists.");
        if (belongsToRealPlayer(name, listedNames())) return Optional.of("That name belongs to a real player.");
        Settings s = plugin.settings();
        FakeProfile profile = newProfile(name,
                group != null ? group : s.groups().get(ThreadLocalRandom.current().nextInt(s.groups().size())),
                ping != null ? ping : s.ping().random());
        profiles.put(key(name), profile);
        dirty = true;
        requestSkin(profile);
        return Optional.empty();
    }

    public List<FakeProfile> generate(int count, Theme theme) {
        Settings s = plugin.settings();
        Set<String> listed = listedNames();
        List<FakeProfile> created = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Optional<String> name = generator.generate(theme,
                    n -> profiles.containsKey(key(n)) || belongsToRealPlayer(n, listed));
            if (name.isEmpty()) break;
            FakeProfile profile = newProfile(name.get(),
                    s.groups().get(ThreadLocalRandom.current().nextInt(s.groups().size())), s.ping().random());
            profiles.put(key(profile.name()), profile);
            created.add(profile);
        }
        if (!created.isEmpty()) dirty = true;
        return created;
    }

    public boolean remove(String name) {
        disconnect(name, true);
        boolean removed = profiles.remove(key(name)) != null;
        dirty |= removed;
        return removed;
    }

    public int clear() {
        int count = profiles.size();
        plugin.tab().remove(active.values());
        active.clear();
        profiles.clear();
        dirty = true;
        return count;
    }

    public boolean connect(String name, boolean announce, long sessionEnd) {
        FakeProfile profile = profiles.get(key(name));
        if (profile == null || active.containsKey(key(name))) return false;
        if (Bukkit.getPlayerExact(profile.name()) != null) return false;
        ActiveFake fake = new ActiveFake(profile, System.currentTimeMillis(), sessionEnd);
        active.put(key(name), fake);
        plugin.tab().add(fake);
        requestSkin(profile);
        if (announce) announce("format.join", profile.name());
        return true;
    }

    public boolean disconnect(String name, boolean announce) {
        ActiveFake fake = active.remove(key(name));
        if (fake == null) return false;
        plugin.tab().remove(List.of(fake));
        if (announce) announce("format.quit", fake.profile().name());
        return true;
    }

    private void announce(String path, String name) {
        if (plugin.settings().joinQuitMessages() && realCount > 0) {
            Bukkit.getServer().sendMessage(plugin.messages().format(path, Placeholder.unparsed("name", name)));
        }
    }

    public void requestSkin(FakeProfile profile) {
        String owner = profile.skinOwner();
        boolean hadSkin = plugin.skins().cached(owner).isPresent();
        plugin.skins().fetch(owner).thenAccept(result -> plugin.runGlobal(() -> {
            if (profiles.get(key(profile.name())) != profile || !profile.skinOwner().equals(owner)) return;
            if (result.unknownAccount()) {
                List<String> pool = plugin.settings().skinPool().stream().filter(o -> !o.equalsIgnoreCase(owner)).toList();
                // Only fall back once from the profile's own name, so a bad pool cannot loop.
                if (!pool.isEmpty() && owner.equalsIgnoreCase(profile.name())) {
                    profile.skinOwner(pool.get(ThreadLocalRandom.current().nextInt(pool.size())));
                    markDirty();
                    requestSkin(profile);
                }
            } else if (!hadSkin && result.skin().isPresent()) {
                online(profile.name()).ifPresent(plugin.tab()::refresh);
            }
        }));
    }

    public void setSkin(FakeProfile profile, String owner) {
        profile.skinOwner(owner);
        markDirty();
        online(profile.name()).ifPresent(plugin.tab()::refresh);
        String current = owner;
        plugin.skins().fetch(current).thenAccept(r -> plugin.runGlobal(() -> {
            if (profile.skinOwner().equals(current)) online(profile.name()).ifPresent(plugin.tab()::refresh);
        }));
    }

    /** Random-walks each ping around its base and pushes the change to clients. */
    public void fluctuatePings() {
        int range = plugin.settings().pingRange();
        for (ActiveFake fake : active.values()) {
            int base = fake.profile().basePing();
            int step = ThreadLocalRandom.current().nextInt(-4, 5);
            fake.ping(Math.max(1, Math.clamp(fake.ping() + step, base - range, base + range)));
        }
        plugin.tab().updateLatency(active.values());
    }

    public void markDirty() {
        dirty = true;
    }

    public void saveAsyncIfDirty() {
        if (!dirty) return;
        dirty = false;
        Runnable write = store.snapshot(profiles.values());
        Bukkit.getAsyncScheduler().runNow(plugin, task -> write.run());
    }

    public void saveIfDirty() {
        if (dirty) saveNow();
    }

    public void saveNow() {
        dirty = false;
        store.snapshot(profiles.values()).run();
    }
}
