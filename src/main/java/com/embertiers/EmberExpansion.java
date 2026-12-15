package com.embertiers;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.Map;

/**
 * %embertiers_best%        best tier, e.g. HT3
 * %embertiers_best_mode%   gamemode of the best tier
 * %embertiers_region%      region
 * %embertiers_tier_sword%  tier in one gamemode (any gamemode name)
 * %embertiers_prefix%      the same prefix used in chat
 */
public class EmberExpansion extends PlaceholderExpansion {
    private final EmberTiers plugin;

    public EmberExpansion(EmberTiers plugin) {
        this.plugin = plugin;
    }

    @Override public String getIdentifier() { return "embertiers"; }
    @Override public String getAuthor() { return "EmberTiers"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null || player.getName() == null) return "";
        String name = player.getName();
        switch (params.toLowerCase()) {
            case "prefix": return plugin.prefixFor(name);
            case "best": {
                String[] shown = plugin.shown(name);
                return shown == null ? "" : shown[1];
            }
            case "best_mode": {
                String[] shown = plugin.shown(name);
                return shown == null ? "" : shown[0];
            }
            case "region": {
                EmberTiers.Entry entry = plugin.entryOf(name);
                return entry == null ? "" : entry.region;
            }
            default:
                if (params.toLowerCase().startsWith("tier_")) {
                    String mode = params.substring(5);
                    EmberTiers.Entry entry = plugin.entryOf(name);
                    if (entry == null) return "";
                    for (Map.Entry<String, String> tier : entry.tiers.entrySet()) {
                        if (tier.getKey().equalsIgnoreCase(mode)) return tier.getValue();
                    }
                }
                return "";
        }
    }
}
