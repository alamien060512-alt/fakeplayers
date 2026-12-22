package dev.faketab.profile;

import dev.faketab.model.Enums;
import dev.faketab.model.FakeProfile;
import dev.faketab.model.Mood;
import dev.faketab.model.Persona;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Reads and writes players.yml. */
public final class ProfileStore {
    private final Path file;
    private final Logger logger;
    private long written;
    private long sequence;

    public ProfileStore(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    public List<FakeProfile> load() {
        List<FakeProfile> result = new ArrayList<>();
        if (!Files.exists(file)) return result;
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file.toFile());
        } catch (Exception e) {
            // Keep the broken file for the admin instead of overwriting it on the next save.
            Path backup = file.resolveSibling("players.yml.broken-" + System.currentTimeMillis());
            try {
                Files.move(file, backup);
            } catch (IOException ignored) {
            }
            logger.log(Level.SEVERE, "players.yml is unreadable, moved to " + backup.getFileName(), e);
            return result;
        }
        ConfigurationSection section = yaml.getConfigurationSection("players");
        if (section == null) return result;
        for (String name : section.getKeys(false)) {
            ConfigurationSection s = section.getConfigurationSection(name);
            if (s == null || !NameGenerator.isValid(name)) continue;
            try {
                result.add(new FakeProfile(
                        UUID.fromString(s.getString("uuid", "")),
                        name,
                        s.getString("group", "default"),
                        s.getInt("ping", 60),
                        s.getString("skin", name),
                        Enums.parse(Persona.class, s.getString("persona")).orElse(Persona.CASUAL),
                        Enums.parse(Mood.class, s.getString("mood")).orElse(Mood.NEUTRAL),
                        s.getDouble("balance", 500)));
            } catch (IllegalArgumentException e) {
                logger.warning("Skipping invalid profile in players.yml: " + name);
            }
        }
        return result;
    }

    /** Serialises on the calling thread; the returned task does the disk write. */
    public Runnable snapshot(Collection<FakeProfile> profiles) {
        YamlConfiguration yaml = new YamlConfiguration();
        for (FakeProfile p : profiles) {
            String base = "players." + p.name() + ".";
            yaml.set(base + "uuid", p.uuid().toString());
            yaml.set(base + "group", p.group());
            yaml.set(base + "ping", p.basePing());
            yaml.set(base + "skin", p.skinOwner());
            yaml.set(base + "persona", p.persona().key());
            yaml.set(base + "mood", p.mood().key());
            yaml.set(base + "balance", p.balance());
        }
        String data = yaml.saveToString();
        long id;
        synchronized (this) {
            id = ++sequence;
        }
        return () -> write(id, data);
    }

    private synchronized void write(long id, String data) {
        if (id < written) return; // a newer snapshot is already on disk
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("players.yml.tmp");
            Files.writeString(tmp, data, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            written = id;
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not save players.yml", e);
        }
    }
}
