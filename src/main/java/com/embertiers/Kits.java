package com.embertiers;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Kits used by duels. Edit the lists below to change them. */
public final class Kits {

    /** One item stack of a kit (optionally a potion with an effect). */
    public static final class Entry {
        public final Material material;
        public final int amount;
        public final PotionType potion;   // null for normal items

        Entry(Material material, int amount, PotionType potion) {
            this.material = material;
            this.amount = amount;
            this.potion = potion;
        }

        private boolean potSword;

        public ItemStack build() {
            ItemStack stack = new ItemStack(material, amount);
            if (potion != null) {
                ItemMeta meta = stack.getItemMeta();
                if (meta instanceof PotionMeta) {
                    ((PotionMeta) meta).setBasePotionType(potion);
                    stack.setItemMeta(meta);
                }
            }
            if (potSword) {
                stack.addEnchantment(org.bukkit.enchantments.Enchantment.SHARPNESS, 5);
                stack.addEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 3);
                stack.addEnchantment(org.bukkit.enchantments.Enchantment.FIRE_ASPECT, 2);
            }
            return stack;
        }

        /** True when this inventory stack is the item this entry gives. */
        public boolean matches(ItemStack stack) {
            if (stack == null || stack.getType() != material) return false;
            if (potion == null) return true;
            ItemMeta meta = stack.getItemMeta();
            return meta instanceof PotionMeta && ((PotionMeta) meta).getBasePotionType() == potion;
        }
    }

    public static final class Kit {
        public final Material icon;
        public final Material[] armor;   // helmet, chestplate, leggings, boots
        public final List<Entry> items = new ArrayList<>();
        public Entry offhand;

        Kit(Material icon, Material[] armor) {
            this.icon = icon;
            this.armor = armor;
        }

        Kit add(Material material, int amount) {
            items.add(new Entry(material, amount, null));
            return this;
        }

        Kit potion(PotionType type, int count) {
            for (int i = 0; i < count; i++) items.add(new Entry(Material.SPLASH_POTION, 1, type));
            return this;
        }

        Kit off(Material material, int amount) {
            offhand = new Entry(material, amount, null);
            return this;
        }
    }

    public static final String[] MODES = {"Vanilla", "UHC", "Pot", "NethOP", "SMP", "Sword", "Axe", "Mace"};

    private static final Map<String, Kit> KITS = new HashMap<>();

    private static Material[] diamond() {
        return new Material[]{Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
                Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS};
    }

    private static Material[] netherite() {
        return new Material[]{Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
                Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS};
    }

    static {
        // Vanilla: netherite, crystals, pearls, totems
        Kit vanilla = new Kit(Material.END_CRYSTAL, netherite())
                .add(Material.NETHERITE_SWORD, 1).add(Material.ENDER_PEARL, 16).add(Material.GOLDEN_APPLE, 64)
                .add(Material.OBSIDIAN, 64).add(Material.END_CRYSTAL, 64).add(Material.COBWEB, 64)
                .add(Material.CROSSBOW, 1).add(Material.NETHERITE_PICKAXE, 1).add(Material.ENDER_PEARL, 16)
                .add(Material.ENDER_PEARL, 16).add(Material.ENDER_PEARL, 16).add(Material.GOLDEN_APPLE, 64)
                .add(Material.GOLDEN_APPLE, 64).add(Material.OBSIDIAN, 64).add(Material.END_CRYSTAL, 64)
                .add(Material.OBSIDIAN, 64).add(Material.END_CRYSTAL, 64);
        for (int i = 0; i < 8; i++) vanilla.add(Material.TOTEM_OF_UNDYING, 1);
        vanilla.off(Material.TOTEM_OF_UNDYING, 1);
        KITS.put("Vanilla", vanilla);

        // UHC: diamond, buckets, bow, blocks
        KITS.put("UHC", new Kit(Material.GOLDEN_APPLE, diamond())
                .add(Material.DIAMOND_SWORD, 1).add(Material.DIAMOND_PICKAXE, 1).add(Material.GOLDEN_APPLE, 8)
                .add(Material.WATER_BUCKET, 1).add(Material.LAVA_BUCKET, 1).add(Material.BOW, 1)
                .add(Material.OAK_PLANKS, 64).add(Material.COBWEB, 64).add(Material.ARROW, 64)
                .add(Material.WATER_BUCKET, 1).add(Material.WATER_BUCKET, 1).add(Material.LAVA_BUCKET, 1)
                .add(Material.OAK_PLANKS, 64).add(Material.COBWEB, 64).add(Material.COOKED_BEEF, 32)
                .off(Material.SHIELD, 1));

        // Pot: diamond armor and a full inventory of splash potions
        Kit pot = new Kit(Material.SPLASH_POTION, diamond()).add(Material.DIAMOND_SWORD, 1)
                .potion(PotionType.STRONG_HEALING, 8)
                .potion(PotionType.STRONG_HEALING, 20)
                .potion(PotionType.STRONG_SWIFTNESS, 3)
                .potion(PotionType.LONG_FIRE_RESISTANCE, 2)
                .potion(PotionType.STRONG_STRENGTH, 2)
                .off(Material.COOKED_BEEF, 5);
        pot.items.get(0).potSword = true;
        KITS.put("Pot", pot);

        // Netherite OP: netherite armor and potions
        Kit neth = new Kit(Material.NETHERITE_SWORD, netherite()).add(Material.NETHERITE_SWORD, 1)
                .potion(PotionType.STRONG_HEALING, 8)
                .potion(PotionType.STRONG_HEALING, 18)
                .potion(PotionType.STRONG_SWIFTNESS, 4)
                .potion(PotionType.LONG_FIRE_RESISTANCE, 2)
                .potion(PotionType.STRONG_STRENGTH, 3)
                .off(Material.GOLDEN_APPLE, 64);
        KITS.put("NethOP", neth);

        // SMP: netherite gear, golden apples, pearls, potions
        Kit smp = new Kit(Material.ENDER_PEARL, netherite())
                .add(Material.NETHERITE_SWORD, 1).add(Material.GOLDEN_APPLE, 64).add(Material.ENDER_PEARL, 16)
                .add(Material.NETHERITE_AXE, 1).add(Material.GOLDEN_APPLE, 64).add(Material.ENDER_PEARL, 16)
                .add(Material.GOLDEN_APPLE, 64).add(Material.GOLDEN_APPLE, 64).add(Material.GOLDEN_APPLE, 64)
                .potion(PotionType.STRONG_SWIFTNESS, 6)
                .potion(PotionType.LONG_FIRE_RESISTANCE, 4)
                .potion(PotionType.STRONG_HEALING, 6)
                .add(Material.ENDER_PEARL, 16).add(Material.ENDER_PEARL, 16)
                .off(Material.TOTEM_OF_UNDYING, 1);
        KITS.put("SMP", smp);

        // Sword: diamond armor, sword, shield
        KITS.put("Sword", new Kit(Material.DIAMOND_SWORD, diamond())
                .add(Material.DIAMOND_SWORD, 1).off(Material.SHIELD, 1));

        // Axe: diamond armor, axe, tools and ranged
        KITS.put("Axe", new Kit(Material.DIAMOND_AXE, diamond())
                .add(Material.DIAMOND_AXE, 1).add(Material.DIAMOND_SWORD, 1).add(Material.BOW, 1)
                .add(Material.CROSSBOW, 1).add(Material.ARROW, 5).off(Material.SHIELD, 1));

        // Mace: netherite armor, mace, wind charges, pearls
        Kit mace = new Kit(Material.MACE, netherite())
                .add(Material.NETHERITE_SWORD, 1).add(Material.MACE, 1).add(Material.ENDER_PEARL, 16)
                .add(Material.GOLDEN_APPLE, 64).add(Material.ELYTRA, 1).add(Material.WIND_CHARGE, 64)
                .add(Material.WIND_CHARGE, 64).add(Material.ENDER_PEARL, 16).add(Material.GOLDEN_APPLE, 64)
                .potion(PotionType.STRONG_SWIFTNESS, 4)
                .potion(PotionType.STRONG_HEALING, 4)
                .add(Material.GOLDEN_APPLE, 64).add(Material.GOLDEN_APPLE, 64)
                .off(Material.TOTEM_OF_UNDYING, 1);
        KITS.put("Mace", mace);
    }

    private Kits() {}

    public static Kit get(String mode) {
        return KITS.get(mode);
    }

    public static ItemStack[] armorOf(Kit kit) {
        // Bukkit wants boots first
        ItemStack[] out = new ItemStack[4];
        for (int i = 0; i < 4; i++) out[3 - i] = new ItemStack(kit.armor[i], 1);
        if (kit == KITS.get("Pot")) {
            for (ItemStack piece : out) {
                piece.addEnchantment(org.bukkit.enchantments.Enchantment.PROTECTION, 4);
                piece.addEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 3);
            }
            out[0].addEnchantment(org.bukkit.enchantments.Enchantment.FEATHER_FALLING, 4);
        }
        return out;
    }
}
