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

    private static final int[] MODE_SLOTS = {10, 11, 12, 13, 14, 15, 16, 22, 31};

    /** Marks our own menus. */
    static final class Menu implements InventoryHolder {
        final String type;   // queue, kits, edit:<mode>, settings, duel
        Inventory inventory;
        UUID target;         // for the duel menu: who is being challenged

        boolean subtiers;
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
        if (plugin.staffMode.active(p)) return;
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
        if (type.equals("queue")) {
            openQueue(p, false);
            return;
        }
        Menu menu = new Menu(type);
        Inventory inv = frame(menu, 5, title);
        for (int i = 0; i < Kits.MODES.length; i++) {
            String mode = Kits.MODES[i];
            Kits.Kit kit = Kits.get(mode);
            inv.setItem(MODE_SLOTS[i], item(kit.icon, "&e&l" + mode, "&7Click to edit your layout"));
        }
        p.openInventory(inv);
    }

    private void openQueue(Player p, boolean subtiers) {
        if (duels.busy(p) || plugin.staffMode.active(p)) {
            p.sendMessage(c("&cFinish your duel or exit staff mode first."));
            return;
        }
        Menu menu = new Menu("queue");
        menu.subtiers = subtiers;
        Inventory inv = frame(menu, 5, "&9⚒ Select Kit &8• &6EmberTiers");
        for (int slot = 10; slot <= 34; slot++) {
            if (slot % 9 != 0 && slot % 9 != 8)
                inv.setItem(slot, slot / 9 == 2 ? item(Material.CYAN_STAINED_GLASS_PANE, " ") : null);
        }
        for (int i = 0; i < Kits.MODES.length; i++) {
            if ((i >= 8) != subtiers) continue;
            String mode = Kits.MODES[i];
            Material icon = mode.startsWith("Axe") ? Material.SHIELD : Kits.get(mode).icon;
            inv.setItem(MODE_SLOTS[i], item(icon, "&e&l" + mode,
                mode.startsWith("Axe") ? "&bShield equipped in offhand" : "&7Practice duel",
                "&7Waiting: &f" + duels.queued(mode), "&aClick to join", "&8/queue " + mode));
        }
        inv.setItem(28, item(Material.RED_DYE, "&cLeave queue"));
        inv.setItem(34, item(Material.BOOK, "&eKit editor", "&7Rearrange your inventory"));
        inv.setItem(40, item(Material.MUSIC_DISC_WAIT, "&e&lKit Pages",
            subtiers ? "&8• Main Kits" : "&b▶ Main Kits", subtiers ? "&b▶ Subtiers" : "&8• Subtiers",
            "&7Click to switch pages"));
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

    private record Toggle(int slot, String key, String title, String hint, Material icon) {}
    private static final List<Toggle> OPTIONS = List.of(
        new Toggle(11, "requests", "Duel requests", "Allow direct challenges", Material.DIAMOND_SWORD),
        new Toggle(13, "party", "Party invites", "Allow party invitations", Material.GOAT_HORN),
        new Toggle(15, "results", "Duel announcements", "See other players' results", Material.PAPER),
        new Toggle(20, "chat", "Chat tier", "Show your tier on your messages", Material.NAME_TAG),
        new Toggle(22, "tab", "Tab tier", "Show your tier in the player list", Material.PLAYER_HEAD),
        new Toggle(24, "sidebar", "Scoreboard", "Display the EmberTiers sidebar", Material.MAP)
    );

    private void openSettings(Player p) {
        Menu menu = new Menu("settings");
        Inventory inv = frame(menu, 4, "&6EmberTiers &8• Settings");
        for (Toggle opt : OPTIONS) {
            boolean on = plugin.setting(p.getUniqueId(), opt.key(), true);
            inv.setItem(opt.slot(), item(opt.icon(), "&f" + opt.title() + (on ? " &aON" : " &cOFF"),
                    "&7" + opt.hint(), "", on ? "&eClick to turn off" : "&eClick to turn on"));
        }
        inv.setItem(31, item(Material.BARRIER, "&cClose", "&7Preferences save automatically"));
        p.openInventory(inv);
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
            if (protectedPlayer(p) && !plugin.staffMode.active(p)) event.setCancelled(true);   // lobby hotbar can't be moved around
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
            boolean queue = menu.type.equals("queue");
            if (!queue && !enabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder() != menu
                        || duels.inDuel(p.getUniqueId())) return;
                if (queue && slot == 40) { openQueue(p, !menu.subtiers); return; }
                if (queue && slot == 28) { duels.leaveQueue(p, true); p.closeInventory(); return; }
                if (queue && slot == 34) {
                    if (enabled()) openModeMenu(p, "kits", "&6Kit Editor");
                    else p.sendMessage(c("&7Kit editing requires the lobby."));
                    return;
                }
                for (int i = 0; i < MODE_SLOTS.length; i++) {
                    if (MODE_SLOTS[i] != slot || (queue && (i >= 8) != menu.subtiers)) continue;
                    if (queue) {
                        p.closeInventory();
                        duels.joinQueue(p, Kits.MODES[i]);
                    } else openEditor(p, Kits.MODES[i]);
                    return;
                }
            });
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
        } else if (menu.type.equals("settings")) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder() != menu) return;
                if (slot == 31) { p.closeInventory(); return; }
                for (Toggle opt : OPTIONS) {
                    if (slot != opt.slot()) continue;
                    UUID id = p.getUniqueId();
                    boolean next = !plugin.setting(id, opt.key(), true);
                    plugin.setSetting(id, opt.key(), next);
                    if (opt.key().equals("tab")) plugin.updateTab(p);
                    if (opt.key().equals("party") && !next) partyInvites.remove(id);
                    openSettings(p);
                    return;
                }
            });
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
        if (plugin.staffMode.active(event.getPlayer())) return;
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
        final Player p = event.getPlayer();
        if (plugin.staffMode.recoverOnJoin(p)) return;
        if (!enabled()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !plugin.staffMode.active(p) && !duels.busy(p)) {
                sendToLobby(p);
                if (duels.isQueued(p.getUniqueId())) showLeaveItem(p);
            }
        }, 5L);
    }

    // ---------------- parties ----------------
    List<String> partySuggestions(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1)
            return List.of("create", "invite", "accept", "deny", "leave", "list", "help").stream()
                    .filter(sub -> sub.regionMatches(true, 0, args[0], 0, args[0].length())).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("invite") && sender instanceof Player p)
            return Bukkit.getOnlinePlayers().stream()
                    .filter(t -> !t.equals(p) && p.canSee(t) && !parties.containsKey(t.getUniqueId()))
                    .map(Player::getName)
                    .filter(n -> n.regionMatches(true, 0, args[1], 0, args[1].length())).sorted().toList();
        return List.of();
    }

    private void partyHelp(Player p) {
        p.sendMessage(c("&6EmberTiers &8• &fParty"));
        p.sendMessage(c("&e/party create &7• &e/party invite <player>"));
        p.sendMessage(c("&e/party accept &7• &e/party deny &7• &e/party list &7• &e/party leave"));
    }

    @EventHandler
    public void onPartyQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        Player p = event.getPlayer();
        partyInvites.remove(p.getUniqueId());
        if (parties.containsKey(p.getUniqueId())) leaveParty(p);
    }

    private void createParty(Player p) {
        if (parties.containsKey(p.getUniqueId())) {
            p.sendMessage(c("&7You're already in a party. /party list, /party invite <player>, /party leave"));
            return;
        }
        partyInvites.remove(p.getUniqueId());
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
            partyInvites.values().removeIf(party.leader::equals);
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
        if (command.getName().equalsIgnoreCase("setting")) {
            openSettings(p);
            return true;
        }
        if (command.getName().equalsIgnoreCase("spawn")) {
            if (duels.inDuel(p.getUniqueId())) p.sendMessage(c("&cFinish your duel first."));
            else if (!enabled() || spawn() == null) p.sendMessage(c("&cSpawn has not been set."));
            else {
                duels.leaveQueue(p, false);
                if (!p.teleport(spawn())) p.sendMessage(c("&cTeleport cancelled."));
            }
            return true;
        }
        if (command.getName().equalsIgnoreCase("queue")) {
            if (args.length == 0) { openQueue(p, false); return true; }
            String kit = args[0];
            if (kit.equalsIgnoreCase("Crystal")) kit = "Vanilla";
            if (kit.equalsIgnoreCase("NethPot")) kit = "NethOP";
            for (String mode : Kits.MODES) {
                if (args.length == 1 && mode.equalsIgnoreCase(kit)) {
                    duels.joinQueue(p, mode);
                    return true;
                }
            }
            p.sendMessage(c("&e/queue &7" + String.join(", ", Kits.MODES)));
            return true;
        }
        if (args.length == 0) {
            partyHelp(p);
            if (!parties.containsKey(p.getUniqueId())) return true;
        }
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(java.util.Locale.ROOT);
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
                Player target = args.length == 2 ? Bukkit.getPlayerExact(args[1]) : null;
                if (target == null || target.equals(p) || !p.canSee(target)) {
                    p.sendMessage(ChatColor.RED + "Use /party invite <online player>.");
                    return true;
                }
                if (parties.containsKey(target.getUniqueId()) || !plugin.setting(target.getUniqueId(), "party", true)) {
                    p.sendMessage(c("&cThat player is unavailable for party invites."));
                    return true;
                }
                partyInvites.put(target.getUniqueId(), p.getUniqueId());
                p.sendMessage(c("&dInvite sent to &e" + target.getName() + "&d."));
                target.sendMessage(c("&e" + p.getName() + " &dinvited you to a party. Type &a/party accept&d."));
                return true;
            }
            case "deny":
                p.sendMessage(c(partyInvites.remove(p.getUniqueId()) == null ? "&7No pending invite." : "&7Invite declined."));
                return true;
            case "accept": {
                UUID leaderId = partyInvites.remove(p.getUniqueId());
                Party party = leaderId == null ? null : parties.get(leaderId);
                if (party == null) {
                    p.sendMessage(ChatColor.RED + "You have no party invite.");
                    return true;
                }
                if (parties.containsKey(p.getUniqueId()) || !leaderId.equals(party.leader)) {
                    p.sendMessage(c("&cCannot join this party. Check /party list."));
                    return true;
                }
                party.members.add(p.getUniqueId());
                parties.put(p.getUniqueId(), party);
                for (UUID id : party.members) {
                    Player m = Bukkit.getPlayer(id);
                    if (m != null) m.sendMessage(c("&e" + p.getName() + " &djoined the party."));
                }
                return true;
            }
            default:
                partyHelp(p);
                return true;
            case "list": {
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
