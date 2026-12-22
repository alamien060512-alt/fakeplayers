package dev.faketab.chat;

import dev.faketab.ai.ContextualEngine;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/** messages.yml, with the bundled file as defaults for missing keys. */
public final class Messages {
    private final YamlConfiguration yaml;

    public Messages(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    /** Values passed as unparsed placeholders are never interpreted as MiniMessage. */
    public Component format(String path, TagResolver... resolvers) {
        return MiniMessage.miniMessage().deserialize(yaml.getString(path, path), resolvers);
    }

    public String random(String path, String fallback) {
        List<String> list = yaml.getStringList(path);
        return list.isEmpty() ? fallback : list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    public ContextualEngine contextualEngine() {
        Map<String, List<String>> lines = new HashMap<>();
        for (ContextualEngine.Intent intent : ContextualEngine.Intent.values()) {
            lines.put(intent.key(), yaml.getStringList("chat." + intent.key()));
        }
        Map<String, List<String>> personas = new HashMap<>();
        ConfigurationSection section = yaml.getConfigurationSection("chat.persona");
        if (section != null) {
            section.getKeys(false).forEach(k -> personas.put(k, section.getStringList(k)));
        }
        return new ContextualEngine(lines, personas, new Random());
    }
}
