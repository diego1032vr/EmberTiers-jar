package com.embertiers;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Lobby hotbar (Queue Duels, Create Party, Kit Editor, Settings), menus, protection and parties. */
public class LobbyManager implements Listener, CommandExecutor {
    private static final String QUEUE_ITEM = "&9&lQueue Duels";
    private static final String PARTY_ITEM = "&d&lCreate Party";
    private static final String STATS_ITEM = "&c&lMy Tiers";
    private static final String KIT_ITEM = "&c&lKit Editor";
    private static final String SETTINGS_ITEM = "&7&lSettings";
    private static final String SPAWN_ITEM = "&a&lSpawn";
    private static final String LEAVE_ITEM = "&c&lLeave Queue";

    private static final int[] MODE_SLOTS = {10, 12, 14, 16, 19, 21, 23, 25};

    /** Marks our own menus. */
    static final class Menu implements InventoryHolder {
        final String type;   // queue, kits, edit:<mode>, settings, duel
        Inventory inventory;
        UUID target;         // for the duel menu: who is being challenged

        Menu(String type) {
            this.type = type;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final class Party {
        UUID leader;
        final Set<UUID> members = new HashSet<>();
    }

    private final EmberTiers plugin;
    private final DuelManager duels;
    private final Map<UUID, Party> parties = new HashMap<>();
    private final Map<UUID, UUID> partyInvites = new HashMap<>();

    public LobbyManager(EmberTiers plugin, DuelManager duels) {
        this.plugin = plugin;
        this.duels = duels;
        duels.lobby = this;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickLobby, 10L, 10L);
    }

    private static String c(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    // ---------------- lobby state ----------------
    public boolean enabled() {
        return plugin.getConfig().getBoolean("lobby.enabled", false);
    }

    public Location spawn() {
        World world = Bukkit.getWorld(plugin.getConfig().getString("lobby.spawn.world", ""));
        if (world == null) return null;
        return new Location(world,
                plugin.getConfig().getDouble("lobby.spawn.x", 0),
                plugin.getConfig().getDouble("lobby.spawn.y", 64),
                plugin.getConfig().getDouble("lobby.spawn.z", 0),
                (float) plugin.getConfig().getDouble("lobby.spawn.yaw", 0),
                (float) plugin.getConfig().getDouble("lobby.spawn.pitch", 0));
    }

    public void sendToLobby(Player p) {
        Location at = spawn();
        if (at != null) p.teleport(at);
        giveHotbar(p);
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material, 1);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(c(name));
        List<String> lines = new ArrayList<>();
        for (String line : lore) lines.add(c(line));
        if (!lines.isEmpty()) meta.setLore(lines);
        stack.setItemMeta(meta);
        return stack;
    }

    public void giveHotbar(Player p) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(new ItemStack[4]);
        p.getInventory().setItem(0, item(Material.IRON_SWORD, QUEUE_ITEM, "&7Right click to queue a duel"));
        p.getInventory().setItem(1, item(Material.GOAT_HORN, PARTY_ITEM, "&7Right click to start a party"));
        p.getInventory().setItem(2, item(Material.BOOK, STATS_ITEM, "&7Right click to see your tiers"));
        p.getInventory().setItem(6, item(Material.WRITABLE_BOOK, KIT_ITEM, "&7Right click to change your kit layout"));
        p.getInventory().setItem(7, item(Material.GRINDSTONE, SETTINGS_ITEM, "&7Right click to open settings"));
        p.getInventory().setItem(8, item(Material.COMPASS, SPAWN_ITEM, "&7Right click to go to spawn"));
        p.getInventory().setHeldItemSlot(0);
    }

    /** Shown in the hotbar while someone is waiting in a queue. */
    public void showLeaveItem(Player p) {
        if (!enabled()) return;
        p.getInventory().setItem(4, item(Material.RED_DYE, LEAVE_ITEM, "&7Right click to leave the queue"));
    }

    public void hideLeaveItem(Player p) {
        if (!enabled()) return;
        p.getInventory().setItem(4, null);
    }

    private boolean named(ItemStack stack, String name) {
        if (stack == null || !stack.hasItemMeta()) return false;
        ItemMeta meta = stack.getItemMeta();
        return meta != null && meta.hasDisplayName() && meta.getDisplayName().equals(c(name));
    }

    /** True when this player is in the lobby and should be protected (not building, not duelling). */
    private boolean protectedPlayer(Player p) {
        return enabled() && !duels.inDuel(p.getUniqueId()) && p.getGameMode() != GameMode.CREATIVE;
    }

    // ---------------- hotbar clicks ----------------
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = event.getPlayer();
        ItemStack held = event.getItem();
        if (held == null) return;
        if (named(held, QUEUE_ITEM)) {
            event.setCancelled(true);
            openModeMenu(p, "queue", "&9Queue Duels");
        } else if (named(held, KIT_ITEM)) {
            event.setCancelled(true);
            openModeMenu(p, "kits", "&cKit Editor");
        } else if (named(held, SETTINGS_ITEM)) {
            event.setCancelled(true);
            openSettings(p);
        } else if (named(held, PARTY_ITEM)) {
            event.setCancelled(true);
            createParty(p);
        } else if (named(held, STATS_ITEM)) {
            event.setCancelled(true);
            Bukkit.dispatchCommand(p, "tier");
        } else if (named(held, LEAVE_ITEM)) {
            event.setCancelled(true);
            duels.leaveQueue(p, true);
        } else if (named(held, SPAWN_ITEM)) {
            event.setCancelled(true);
            Location at = spawn();
            if (at != null) p.teleport(at);
        }
    }

    // ---------------- menus ----------------
    private Inventory frame(Menu menu, int rows, String title) {
        Inventory inv = Bukkit.createInventory(menu, rows * 9, c(title));
        menu.inventory = inv;
        ItemStack pane = item(Material.BLUE_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < rows * 9; i++) inv.setItem(i, pane);
        return inv;
    }

    private void openModeMenu(Player p, String type, String title) {
        Menu menu = new Menu(type);
        Inventory inv = frame(menu, 5, title);
        for (int i = 0; i < Kits.MODES.length; i++) {
            String mode = Kits.MODES[i];
            Kits.Kit kit = Kits.get(mode);
            if (type.equals("queue")) {
                inv.setItem(MODE_SLOTS[i], item(kit.icon, "&e&l" + mode,
                        "&7In queue: &f" + duels.queued(mode), "", "&aClick to queue"));
            } else {
                inv.setItem(MODE_SLOTS[i], item(kit.icon, "&e&l" + mode, "&7Click to edit your layout"));
            }
        }
        if (type.equals("queue")) {
            inv.setItem(40, item(Material.BARRIER, "&c&lLeave Queue", "&7Click to leave the queue"));
        }
        p.openInventory(inv);
    }

    /** /duel <player> opens this: pick the kit, then the challenge is sent. */
    public void openChallengeMenu(Player p, Player target) {
        Menu menu = new Menu("duel");
        menu.target = target.getUniqueId();
        Inventory inv = frame(menu, 5, "&6Duel " + target.getName());
        for (int i = 0; i < Kits.MODES.length; i++) {
            Kits.Kit kit = Kits.get(Kits.MODES[i]);
            inv.setItem(MODE_SLOTS[i], item(kit.icon, "&e&l" + Kits.MODES[i],
                    "&7Kit: &f" + Kits.MODES[i], "", "&aClick to challenge " + target.getName()));
        }
        inv.setItem(40, item(Material.CHEST, "&f&lOwn gear", "&7Fight with what you are carrying", "",
                "&aClick to challenge " + target.getName()));
        p.openInventory(inv);
    }

    private static final String[] EFFECTS = {"Off", "Embers", "Hearts", "Stars", "Portal"};
    private static final org.bukkit.Particle[] PARTICLES = {null, org.bukkit.Particle.FLAME,
            org.bukkit.Particle.HEART, org.bukkit.Particle.END_ROD, org.bukkit.Particle.PORTAL};
    private final Map<UUID, Set<UUID>> hidden = new HashMap<>();

    private boolean inLobby(Player p, Location at) {
        return at != null && protectedPlayer(p) && p.getWorld().equals(at.getWorld())
                && p.getGameMode() != GameMode.SPECTATOR;
    }

    void refreshVisibility() {
        Location at = spawn();
        Set<UUID> online = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) online.add(p.getUniqueId());
        hidden.keySet().retainAll(online);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            UUID id = viewer.getUniqueId();
            boolean hide = inLobby(viewer, at) && !plugin.setting(id, "players", true);
            Set<UUID> ids = hidden.computeIfAbsent(id, k -> new HashSet<>());
            ids.retainAll(online);
            if (!hide && ids.isEmpty()) continue;
            for (Player other : Bukkit.getOnlinePlayers()) {
                UUID target = other.getUniqueId();
                if (hide && !id.equals(target) && inLobby(other, at)) {
                    if (ids.add(target)) viewer.hidePlayer(plugin, other);
                } else if (ids.remove(target)) viewer.showPlayer(plugin, other);
            }
        }
    }

    @org.bukkit.event.EventHandler
    public void forgetVisibility(org.bukkit.event.player.PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        hidden.remove(id);
        hidden.values().forEach(ids -> ids.remove(id));
    }

    private void tickLobby() {
        refreshVisibility();
        Location at = spawn();
        for (Player p : Bukkit.getOnlinePlayers()) {
            int effect = plugin.choice(p.getUniqueId(), "effect");
            if (effect <= 0 || effect >= PARTICLES.length || !inLobby(p, at)) continue;
            Location pos = p.getLocation().add(0, 0.35, 0);
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (inLobby(viewer, at) && viewer.canSee(p)
                        && plugin.setting(viewer.getUniqueId(), "particles", true)
                        && viewer.getLocation().distanceSquared(pos) < 1024)
                    viewer.spawnParticle(PARTICLES[effect], pos, 3, .28, .15, .28, .01);
            }
        }
    }

    private void toggle(Inventory inv, Player p, int slot, String key, String label) {
        boolean on = plugin.setting(p.getUniqueId(), key, true);
        inv.setItem(slot, item(on ? Material.LIME_DYE : Material.GRAY_DYE,
                "&e" + label + (on ? ": &aOn" : ": &cOff"), "&7Click to switch"));
    }

    private void openSettings(Player p) {
        Inventory inv = frame(new Menu("settings"), 5, "&8EmberTiers &7/ Settings");
        toggle(inv, p, 10, "requests", "Duel requests");
        toggle(inv, p, 12, "invites", "Party invites");
        toggle(inv, p, 14, "chat", "Tier in chat");
        toggle(inv, p, 16, "players", "Show lobby players");
        toggle(inv, p, 31, "particles", "See lobby effects");
        int effect = plugin.choice(p.getUniqueId(), "effect");
        inv.setItem(29, item(Material.FIREWORK_STAR, "&dCosmetics",
                "&7Selected: &f" + EFFECTS[Math.max(0, Math.min(4, effect))], "&7Click to choose a lobby effect"));
        String map = String.valueOf(plugin.choice(p.getUniqueId(), "map"));
        inv.setItem(33, item(Material.FILLED_MAP, "&6Maps",
                "&7Preferred: &f" + (duels.arenaIds().contains(map) ? duels.mapName(map) : "Random"),
                "&7Busy maps are skipped"));
        p.openInventory(inv);
    }

    private void picker(Player p, boolean maps) {
        String key = maps ? "map" : "effect";
        Inventory inv = frame(new Menu(key), 4, maps ? "&8Preferred map" : "&8Lobby cosmetics");
        int active = plugin.choice(p.getUniqueId(), key);
        java.util.List<String> ids = duels.arenaIds();
        Material[] icons = {Material.BARRIER, Material.BLAZE_POWDER, Material.POPPY,
                Material.NETHER_STAR, Material.ENDER_PEARL};
        for (int i = 0; i < (maps ? 9 : EFFECTS.length); i++) {
            if (maps && i > 0 && !ids.contains(String.valueOf(i))) continue;
            String name = maps ? (i == 0 ? "Random" : duels.mapName(String.valueOf(i))) : EFFECTS[i];
            inv.setItem(9 + i, item(maps ? (i == 0 ? Material.COMPASS : Material.MAP) : icons[i],
                    (active == i ? "&a" : "&f") + name, active == i ? "&aSelected" : "&7Click to select"));
        }
        if (maps && ids.isEmpty()) inv.setItem(13, item(Material.BARRIER, "&cNo arenas configured"));
        inv.setItem(31, item(Material.ARROW, "&eBack to settings"));
        p.openInventory(inv);
    }

    private void settingsClick(Player p, Menu menu, int slot) {
        if (p.getOpenInventory().getTopInventory().getHolder() != menu || duels.inDuel(p.getUniqueId())) return;
        UUID id = p.getUniqueId();
        if (menu.type.equals("settings")) {
            if (slot == 29 || slot == 33) { picker(p, slot == 33); return; }
            String key = switch (slot) {
                case 10 -> "requests";
                case 12 -> "invites";
                case 14 -> "chat";
                case 16 -> "players";
                case 31 -> "particles";
                default -> null;
            };
            if (key == null) return;
            plugin.setSetting(id, key, !plugin.setting(id, key, true));
            if (slot == 16) refreshVisibility();
        } else if (slot != 31) {
            int index = slot - 9;
            if (index < 0 || index > 8) return;
            if (menu.type.equals("map") && index != 0 && !duels.arenaIds().contains(String.valueOf(index))) return;
            if (menu.type.equals("effect") && index >= EFFECTS.length) return;
            plugin.choose(id, menu.type, index);
        }
        openSettings(p);
    }

    private void openEditor(Player p, String mode) {
        Kits.Kit kit = Kits.get(mode);
        Menu menu = new Menu("edit:" + mode);
        Inventory inv = Bukkit.createInventory(menu, 36, c("&cKit layout: " + mode));
        menu.inventory = inv;
        List<Integer> layout = plugin.layout(p.getUniqueId(), mode);
        for (int i = 0; i < kit.items.size() && i < 36; i++) {
            int slot = (layout != null && i < layout.size() && layout.get(i) >= 0 && layout.get(i) < 36)
                    ? layout.get(i) : i;
            inv.setItem(slot, kit.items.get(i).build());
        }
        p.sendMessage(c("&7Move the items where you want them (top row = hotbar). Close the menu to save."));
        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player p = (Player) event.getWhoClicked();
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (!(holder instanceof Menu)) {
            if (protectedPlayer(p)) event.setCancelled(true);   // lobby hotbar can't be moved around
            return;
        }
        Menu menu = (Menu) holder;
        boolean inTop = event.getClickedInventory() != null && event.getClickedInventory().equals(event.getView().getTopInventory());
        if (menu.type.startsWith("edit:")) {
            if (!inTop) event.setCancelled(true);   // only rearrange inside the editor
            return;
        }
        event.setCancelled(true);
        if (!inTop) return;
        int slot = event.getRawSlot();
        if (menu.type.equals("queue") || menu.type.equals("kits")) {
            if (menu.type.equals("queue") && slot == 40) {
                duels.leaveQueue(p, true);
                p.closeInventory();
                return;
            }
            for (int i = 0; i < MODE_SLOTS.length; i++) {
                if (MODE_SLOTS[i] != slot) continue;
                String mode = Kits.MODES[i];
                if (menu.type.equals("queue")) {
                    p.closeInventory();
                    duels.joinQueue(p, mode);
                } else {
                    openEditor(p, mode);
                }
                return;
            }
        } else if (menu.type.equals("duel")) {
            Player target = Bukkit.getPlayer(menu.target);
            String mode = null;
            boolean picked = false;
            if (slot == 40) picked = true;
            for (int i = 0; i < MODE_SLOTS.length; i++) {
                if (MODE_SLOTS[i] == slot) {
                    mode = Kits.MODES[i];
                    picked = true;
                }
            }
            if (!picked) return;
            p.closeInventory();
            if (target == null) {
                p.sendMessage(ChatColor.RED + "That player went offline.");
                return;
            }
            duels.sendRequest(p, target, mode);
        } else if (menu.type.equals("settings") || menu.type.equals("effect") || menu.type.equals("map")) {
            Bukkit.getScheduler().runTask(plugin, () -> settingsClick(p, menu, slot));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof Menu && !((Menu) holder).type.startsWith("edit:")) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof Menu) || !(event.getPlayer() instanceof Player)) return;
        Menu menu = (Menu) holder;
        if (!menu.type.startsWith("edit:")) return;
        Player p = (Player) event.getPlayer();
        String mode = menu.type.substring(5);
        Kits.Kit kit = Kits.get(mode);
        boolean[] used = new boolean[36];
        List<Integer> layout = new ArrayList<>();
        for (int i = 0; i < kit.items.size() && i < 36; i++) {
            int found = -1;
            for (int slot = 0; slot < 36 && found < 0; slot++) {
                ItemStack stack = event.getInventory().getItem(slot);
                if (!used[slot] && kit.items.get(i).matches(stack)) found = slot;
            }
            if (found >= 0) used[found] = true;
            layout.add(found);
        }
        plugin.setLayout(p.getUniqueId(), mode, layout);
        p.sendMessage(c("&aKit layout saved for &e" + mode + "&a."));
    }

    // ---------------- protection ----------------
    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player && protectedPlayer((Player) event.getEntity())) event.setCancelled(true);
    }

    /** No spiders, zombies or creepers in the lobby world. */
    @EventHandler
    public void onMobSpawn(CreatureSpawnEvent event) {
        if (!enabled()) return;
        Location at = spawn();
        Entity mob = event.getEntity();
        if (at != null && mob instanceof Enemy && mob.getWorld().equals(at.getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onHunger(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player && protectedPlayer((Player) event.getEntity())) event.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (protectedPlayer(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (protectedPlayer(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        if (protectedPlayer(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        if (protectedPlayer(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled()) return;
        final Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) sendToLobby(p);
        }, 5L);
    }

    // ---------------- parties ----------------
    private void createParty(Player p) {
        if (parties.containsKey(p.getUniqueId())) {
            p.sendMessage(c("&7You're already in a party. /party list, /party invite <player>, /party leave"));
            return;
        }
        Party party = new Party();
        party.leader = p.getUniqueId();
        party.members.add(p.getUniqueId());
        parties.put(p.getUniqueId(), party);
        p.sendMessage(c("&dParty created. Invite friends with &e/party invite <player>&d."));
    }

    private void leaveParty(Player p) {
        Party party = parties.remove(p.getUniqueId());
        if (party == null) {
            p.sendMessage(ChatColor.GRAY + "You aren't in a party.");
            return;
        }
        party.members.remove(p.getUniqueId());
        if (party.leader.equals(p.getUniqueId())) {
            // the party ends when the leader leaves
            for (UUID id : party.members) {
                parties.remove(id);
                Player m = Bukkit.getPlayer(id);
                if (m != null) m.sendMessage(c("&dThe party was disbanded."));
            }
        } else {
            for (UUID id : party.members) {
                Player m = Bukkit.getPlayer(id);
                if (m != null) m.sendMessage(c("&d" + p.getName() + " left the party."));
            }
        }
        p.sendMessage(c("&dYou left the party."));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) return true;
        Player p = (Player) sender;
        String sub = args.length == 0 ? "list" : args[0].toLowerCase();
        switch (sub) {
            case "create":
                createParty(p);
                return true;
            case "leave":
                leaveParty(p);
                return true;
            case "invite": {
                Party party = parties.get(p.getUniqueId());
                if (party == null || !party.leader.equals(p.getUniqueId())) {
                    p.sendMessage(ChatColor.RED + "Create a party first (and only the leader can invite).");
                    return true;
                }
                Player target = args.length > 1 ? Bukkit.getPlayer(args[1]) : null;
                if (target == null || target.equals(p)) {
                    p.sendMessage(ChatColor.RED + "Use /party invite <online player>.");
                    return true;
                }
                if (!plugin.setting(target.getUniqueId(), "invites", true)) {
                    p.sendMessage(ChatColor.RED + "That player has party invites off.");
                    return true;
                }
                partyInvites.put(target.getUniqueId(), p.getUniqueId());
                p.sendMessage(c("&dInvite sent to &e" + target.getName() + "&d."));
                target.sendMessage(c("&e" + p.getName() + " &dinvited you to a party. Type &a/party accept&d."));
                return true;
            }
            case "accept": {
                UUID leaderId = partyInvites.remove(p.getUniqueId());
                Party party = leaderId == null ? null : parties.get(leaderId);
                if (party == null) {
                    p.sendMessage(ChatColor.RED + "You have no party invite.");
                    return true;
                }
                leaveParty(p);
                party.members.add(p.getUniqueId());
                parties.put(p.getUniqueId(), party);
                for (UUID id : party.members) {
                    Player m = Bukkit.getPlayer(id);
                    if (m != null) m.sendMessage(c("&e" + p.getName() + " &djoined the party."));
                }
                return true;
            }
            default: {
                Party party = parties.get(p.getUniqueId());
                if (party == null) {
                    p.sendMessage(c("&7You aren't in a party. Use &e/party create&7."));
                    return true;
                }
                List<String> names = new ArrayList<>();
                for (UUID id : party.members) {
                    Player m = Bukkit.getPlayer(id);
                    if (m != null) names.add((id.equals(party.leader) ? "*" : "") + m.getName());
                }
                p.sendMessage(c("&dParty: &f" + String.join(", ", names) + " &7(* = leader)"));
                return true;
            }
        }
    }
}
