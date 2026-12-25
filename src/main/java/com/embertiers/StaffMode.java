package com.embertiers;

import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.nio.ByteBuffer;
import java.util.logging.Level;

/** Keep the inactive inventory in the same player save as the equipped one. */
final class StaffMode implements CommandExecutor, Listener {
    private final EmberTiers plugin;
    private final NamespacedKey normal;
    private final NamespacedKey staff;
    private final NamespacedKey restored;

    StaffMode(EmberTiers plugin) {
        this.plugin = plugin;
        normal = new NamespacedKey(plugin, "regular_inventory_v1");
        staff = new NamespacedKey(plugin, "staff_inventory_v1");
        restored = new NamespacedKey(plugin, "staff_restored_on_shutdown");
    }

    boolean active(Player p) {
        return p.getPersistentDataContainer().has(normal);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only.");
            return true;
        }
        boolean exiting = active(p);
        if (!exiting && !p.hasPermission("embertiers.staffmode")) {
            p.sendMessage("§cYou need embertiers.staffmode.");
            return true;
        }
        if (args.length != 0) return false;
        if (p.isDead() || plugin.duels.busy(p) || plugin.duels.isQueued(p.getUniqueId())) {
            p.sendMessage("§cFinish your duel or use /leavequeue first.");
            return true;
        }
        swap(p, exiting);
        return true;
    }

    boolean recoverOnJoin(Player p) {
        PersistentDataContainer data = p.getPersistentDataContainer();
        boolean skipHotbar = data.has(restored);
        data.remove(restored);
        if (!active(p)) return skipHotbar;
        restore(p);
        return true;
    }

    void onShutdown(Player p) {
        if (!active(p)) return;
        p.getPersistentDataContainer().set(restored, PersistentDataType.BYTE, (byte) 1);
        restore(p);
    }

    private void restore(Player p) {
        if (active(p) && !p.isDead()) swap(p, true);
    }

    private void swap(Player p, boolean exiting) {
        if (!p.getItemOnCursor().getType().isAir()) {
            p.sendMessage("§ePut down the item on your cursor before switching.");
            return;
        }
        p.closeInventory();
        PlayerInventory inv = p.getInventory();
        PersistentDataContainer data = p.getPersistentDataContainer();
        NamespacedKey source = exiting ? normal : staff;
        NamespacedKey destination = exiting ? staff : normal;
        ItemStack[] before = inv.getContents();
        int held = inv.getHeldItemSlot();
        byte[] stored = data.get(source, PersistentDataType.BYTE_ARRAY);
        boolean started = false;
        try {
            if (data.has(destination) || (stored == null && exiting))
                throw new IllegalStateException("Conflicting inventory state");
            ItemStack[] next = new ItemStack[before.length];
            int selected = 0;
            if (stored != null) {
                ByteBuffer input = ByteBuffer.wrap(stored);
                selected = input.getInt();
                byte[] bytes = new byte[input.remaining()];
                input.get(bytes);
                next = ItemStack.deserializeItemsFromBytes(bytes);
                if (next.length != before.length || selected < 0 || selected > 8)
                    throw new IllegalStateException("Unexpected inventory format");
            }
            byte[] items = ItemStack.serializeItemsAsBytes(before);
            byte[] snapshot = ByteBuffer.allocate(4 + items.length).putInt(held).put(items).array();
            started = true;
            data.set(destination, PersistentDataType.BYTE_ARRAY, snapshot);
            inv.setContents(next);
            inv.setHeldItemSlot(selected);
            data.remove(source);
            p.saveData();
        } catch (RuntimeException ex) {
            if (started) {
                inv.setContents(before);
                inv.setHeldItemSlot(held);
                data.remove(destination);
                if (stored != null) data.set(source, PersistentDataType.BYTE_ARRAY, stored);
            }
            plugin.getLogger().log(Level.SEVERE, "Could not switch inventory for " + p.getUniqueId(), ex);
            p.sendMessage("§cInventory switch failed. Contact an administrator.");
            return;
        }
        p.sendMessage(exiting ? "§aStaff mode off. Regular inventory restored."
                : "§6Staff mode on. Use /staffmode again to return.");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        if (!active(event.getEntity())) return;
        event.setKeepInventory(true);
        event.getDrops().clear();
    }
}
