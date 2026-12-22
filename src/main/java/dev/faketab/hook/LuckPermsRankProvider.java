package dev.faketab.hook;

import dev.faketab.Settings;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;

import java.util.function.Supplier;

/** Group prefix/suffix from LuckPerms, falling back to config.yml. Only loaded if LuckPerms is present. */
public final class LuckPermsRankProvider extends RankProvider {
    private final LuckPerms luckPerms = LuckPermsProvider.get();

    public LuckPermsRankProvider(Supplier<Settings> settings) {
        super(settings);
    }

    @Override
    public Decoration decoration(String groupName) {
        Group group = luckPerms.getGroupManager().getGroup(groupName);
        if (group != null) {
            var meta = group.getCachedData().getMetaData();
            String prefix = meta.getPrefix();
            String suffix = meta.getSuffix();
            if (prefix != null || suffix != null) return new Decoration(legacy(prefix), legacy(suffix));
        }
        return super.decoration(groupName);
    }

    private static Component legacy(String text) {
        return text == null ? Component.empty() : LegacyComponentSerializer.legacyAmpersand().deserialize(text.replace('§', '&'));
    }
}
