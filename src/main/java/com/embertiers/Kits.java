package com.embertiers;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** Kits used by queued duels. Edit the lists below to change them. */
public final class Kits {
    public static final class Kit {
        public final Material icon;
        public final Material[] armor;   // helmet, chestplate, leggings, boots
        public final Material[] items;
        public final int[] amounts;

        Kit(Material icon, Material[] armor, Material[] items, int[] amounts) {
            this.icon = icon;
            this.armor = armor;
            this.items = items;
            this.amounts = amounts;
        }
    }

    public static final String[] MODES = {"Crystal", "Sword", "Axe", "Mace", "Pot", "NethPot", "UHC", "SMP", "Spear", "Cart"};

    private static final Map<String, Kit> KITS = new HashMap<>();

    private static Material[] diamond() {
        return new Material[]{Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
                Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS};
    }

    private static Material[] netherite() {
        return new Material[]{Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
                Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS};
    }

    private static Material[] iron() {
        return new Material[]{Material.IRON_HELMET, Material.IRON_CHESTPLATE,
                Material.IRON_LEGGINGS, Material.IRON_BOOTS};
    }

    private static void add(String mode, Material icon, Material[] armor, Material[] items, int[] amounts) {
        KITS.put(mode, new Kit(icon, armor, items, amounts));
    }

    static {
        add("Sword", Material.DIAMOND_SWORD, diamond(),
                new Material[]{Material.DIAMOND_SWORD, Material.GOLDEN_APPLE, Material.ENDER_PEARL},
                new int[]{1, 8, 4});
        add("Axe", Material.DIAMOND_AXE, diamond(),
                new Material[]{Material.DIAMOND_AXE, Material.SHIELD, Material.GOLDEN_APPLE},
                new int[]{1, 1, 8});
        add("Mace", Material.MACE, diamond(),
                new Material[]{Material.MACE, Material.WIND_CHARGE, Material.GOLDEN_APPLE},
                new int[]{1, 16, 8});
        add("Crystal", Material.END_CRYSTAL, netherite(),
                new Material[]{Material.NETHERITE_SWORD, Material.END_CRYSTAL, Material.OBSIDIAN,
                        Material.GOLDEN_APPLE, Material.TOTEM_OF_UNDYING},
                new int[]{1, 32, 32, 16, 2});
        add("Pot", Material.SPLASH_POTION, netherite(),
                new Material[]{Material.NETHERITE_SWORD, Material.SPLASH_POTION, Material.GOLDEN_APPLE,
                        Material.ENDER_PEARL},
                new int[]{1, 16, 8, 4});
        add("NethPot", Material.NETHERITE_SWORD, netherite(),
                new Material[]{Material.NETHERITE_SWORD, Material.SPLASH_POTION, Material.GOLDEN_APPLE,
                        Material.TOTEM_OF_UNDYING},
                new int[]{1, 16, 8, 2});
        add("UHC", Material.GOLDEN_APPLE, iron(),
                new Material[]{Material.IRON_SWORD, Material.BOW, Material.ARROW, Material.GOLDEN_APPLE,
                        Material.COOKED_BEEF},
                new int[]{1, 1, 32, 6, 16});
        add("SMP", Material.IRON_SWORD, iron(),
                new Material[]{Material.IRON_SWORD, Material.SHIELD, Material.GOLDEN_APPLE, Material.COOKED_BEEF},
                new int[]{1, 1, 4, 16});
        add("Spear", Material.TRIDENT, diamond(),
                new Material[]{Material.TRIDENT, Material.SHIELD, Material.GOLDEN_APPLE},
                new int[]{1, 1, 8});
        add("Cart", Material.TNT_MINECART, diamond(),
                new Material[]{Material.DIAMOND_SWORD, Material.TNT_MINECART, Material.RAIL, Material.BOW,
                        Material.ARROW, Material.GOLDEN_APPLE},
                new int[]{1, 8, 16, 1, 16, 8});
    }

    private Kits() {}

    public static Kit get(String mode) {
        return KITS.get(mode);
    }

    public static ItemStack[] armorOf(Kit kit) {
        // Bukkit wants boots first
        ItemStack[] out = new ItemStack[4];
        for (int i = 0; i < 4; i++) out[3 - i] = new ItemStack(kit.armor[i], 1);
        return out;
    }
}
