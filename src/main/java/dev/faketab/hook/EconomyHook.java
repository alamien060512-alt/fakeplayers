package dev.faketab.hook;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

/** Vault access. Only loaded if Vault is present. */
public final class EconomyHook {
    /** Call from the global region thread. */
    public boolean withdraw(Player player, double amount) {
        RegisteredServiceProvider<Economy> provider = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (provider == null) return false;
        Economy economy = provider.getProvider();
        return economy.has(player, amount) && economy.withdrawPlayer(player, amount).transactionSuccess();
    }
}
