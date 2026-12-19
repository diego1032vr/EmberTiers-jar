package com.embertiers;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Duels: challenges (/duel), queues, arenas, kits. Everyone goes back to spawn after a duel. */
public class DuelManager implements Listener, CommandExecutor {
    private static final long REQUEST_MILLIS = 30_000;

    private static final class Duel {
        UUID a, b;
        String arena;
        String mode;   // null = fight with your own gear
        long start = System.currentTimeMillis();
    }

    private final EmberTiers plugin;
    LobbyManager lobby;

    private final Map<UUID, UUID> requests = new HashMap<>();
    private final Map<UUID, Long> requestTime = new HashMap<>();
    private final Map<UUID, Duel> duels = new HashMap<>();
    private final Set<String> busyArenas = new HashSet<>();
    private final Map<UUID, Location> back = new HashMap<>();
    private final Map<UUID, ItemStack[]> savedInventory = new HashMap<>();
    private final Map<UUID, ItemStack[]> savedArmor = new HashMap<>();
    private final Map<String, LinkedHashSet<UUID>> queues = new HashMap<>();

    public DuelManager(EmberTiers plugin) {
        this.plugin = plugin;
        // pair up queued players every second
        Bukkit.getScheduler().runTaskTimer(plugin, this::matchmake, 20L, 20L);
    }

    private static String c(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    // ---------------- queue ----------------
    public void joinQueue(Player player, String mode) {
        if (duels.containsKey(player.getUniqueId())) {
            player.sendMessage(ChatColor.RED + "You're in a duel.");
            return;
        }
        leaveQueue(player, false);
        queues.computeIfAbsent(mode, k -> new LinkedHashSet<>()).add(player.getUniqueId());
        player.sendMessage(c("&aQueued for &e" + mode + "&a. Waiting for an opponent... "
                + "(leave with &e/leavequeue&a or the red dye in your hotbar)"));
        if (lobby != null) lobby.showLeaveItem(player);
        if (arenaIds().isEmpty()) {
            player.sendMessage(c("&cNo duel arena is set up yet, so no match can start. "
                    + "An admin must stand at each fighter spot and run &e/duel setarena 1&c and &e/duel setarena 2&c."));
        }
    }

    public boolean leaveQueue(Player player, boolean tell) {
        boolean was = false;
        for (LinkedHashSet<UUID> set : queues.values()) was |= set.remove(player.getUniqueId());
        if (was && lobby != null) lobby.hideLeaveItem(player);
        if (was && tell) player.sendMessage(ChatColor.GRAY + "You left the queue.");
        return was;
    }

    public int queued(String mode) {
        LinkedHashSet<UUID> set = queues.get(mode);
        return set == null ? 0 : set.size();
    }

    public boolean isQueued(UUID id) {
        for (LinkedHashSet<UUID> set : queues.values()) if (set.contains(id)) return true;
        return false;
    }

    // ---- numbers for the scoreboard ----
    public int fights() {
        return duels.size() / 2;
    }

    public int fightingPlayers() {
        return duels.size();
    }

    public int queuedTotal() {
        int total = 0;
        for (LinkedHashSet<UUID> set : queues.values()) total += set.size();
        return total;
    }

    public String queuedMode(UUID id) {
        for (Map.Entry<String, LinkedHashSet<UUID>> e : queues.entrySet()) if (e.getValue().contains(id)) return e.getKey();
        return null;
    }

    public String modeOf(UUID id) {
        Duel d = duels.get(id);
        return d == null || d.mode == null ? "Own gear" : d.mode;
    }

    public String opponentName(UUID id) {
        Duel d = duels.get(id);
        if (d == null) return "-";
        Player other = Bukkit.getPlayer(d.a.equals(id) ? d.b : d.a);
        return other == null ? "-" : other.getName();
    }

    public long startedAt(UUID id) {
        Duel d = duels.get(id);
        return d == null ? System.currentTimeMillis() : d.start;
    }

    public boolean inDuel(UUID id) {
        return duels.containsKey(id);
    }

    private void matchmake() {
        for (Map.Entry<String, LinkedHashSet<UUID>> entry : queues.entrySet()) {
            LinkedHashSet<UUID> set = entry.getValue();
            while (set.size() >= 2) {
                List<UUID> two = new ArrayList<>(set).subList(0, 2);
                String arena = freeArena(two.get(0), two.get(1));
                if (arena == null) return;   // every arena is busy, try again next second

                Player a = Bukkit.getPlayer(two.get(0));
                Player b = Bukkit.getPlayer(two.get(1));
                set.remove(two.get(0));
                set.remove(two.get(1));
                if (a == null || b == null) {
                    if (a != null) set.add(two.get(0));
                    if (b != null) set.add(two.get(1));
                    continue;
                }
                begin(a, b, entry.getKey(), arena);
            }
        }
    }

    // ---------------- arenas ----------------
    List<String> arenaIds() {
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            if (spawn(String.valueOf(i), 1) != null && spawn(String.valueOf(i), 2) != null) ids.add(String.valueOf(i));
        }
        return ids;
    }

    String mapName(String id) {
        return plugin.getConfig().getString("duel.arenas." + id + ".name", "Arena " + id);
    }

    private String freeArena(UUID a, UUID b) {
        List<String> open = arenaIds();
        open.removeAll(busyArenas);
        if (open.isEmpty()) return null;
        java.util.Random random = java.util.concurrent.ThreadLocalRandom.current();
        String first = String.valueOf(plugin.choice(a, "map"));
        String second = String.valueOf(plugin.choice(b, "map"));
        if (open.contains(first) && open.contains(second)) return random.nextBoolean() ? first : second;
        if (open.contains(first)) return first;
        if (open.contains(second)) return second;
        return open.get(random.nextInt(open.size()));
    }

    private Location spawn(String arena, int number) {
        String path = "duel.arenas." + arena + ".spawn" + number + ".";
        String worldName = plugin.getConfig().getString(path + "world", "");
        World world = Bukkit.getWorld(worldName);
        if (world == null) return null;
        return new Location(world,
                plugin.getConfig().getDouble(path + "x", 0),
                plugin.getConfig().getDouble(path + "y", 64),
                plugin.getConfig().getDouble(path + "z", 0),
                (float) plugin.getConfig().getDouble(path + "yaw", 0),
                (float) plugin.getConfig().getDouble(path + "pitch", 0));
    }

    private void saveLocation(String path, Location at) {
        plugin.getConfig().set(path + ".world", at.getWorld().getName());
        plugin.getConfig().set(path + ".x", at.getX());
        plugin.getConfig().set(path + ".y", at.getY());
        plugin.getConfig().set(path + ".z", at.getZ());
        plugin.getConfig().set(path + ".yaw", (double) at.getYaw());
        plugin.getConfig().set(path + ".pitch", (double) at.getPitch());
        plugin.saveConfig();
    }

    // ---------------- command ----------------
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("Only players can duel.");
            return true;
        }
        Player player = (Player) sender;
        if (command.getName().equalsIgnoreCase("leavequeue")) {
            if (!leaveQueue(player, true)) player.sendMessage(ChatColor.GRAY + "You aren't in a queue.");
            return true;
        }
        if (args.length == 0) {
            player.sendMessage(c("&6Duel &7- /duel <player> [mode], /duel accept, /duel deny, /duel leave"));
            return true;
        }
        String first = args[0].toLowerCase();

        if (first.equals("setspawn") || first.equals("setlobby") || first.equals("setarena")) {
            if (!player.hasPermission("embertiers.admin")) {
                player.sendMessage(ChatColor.RED + "You can't do that.");
                return true;
            }
            if (first.equals("setspawn") || first.equals("setlobby")) {
                saveLocation("lobby.spawn", player.getLocation());
                plugin.getConfig().set("lobby.enabled", true);
                plugin.saveConfig();
                player.sendMessage(ChatColor.GREEN + "Spawn saved. The lobby is on, players now get the hotbar menu.");
                return true;
            }
            if (args.length < 2 || !(args[1].equals("1") || args[1].equals("2"))) {
                player.sendMessage(ChatColor.RED + "Use /duel setarena <1|2> [arena number] where you stand.");
                return true;
            }
            String arena = args.length > 2 ? args[2] : "1";
            saveLocation("duel.arenas." + arena + ".spawn" + args[1], player.getLocation());
            player.sendMessage(ChatColor.GREEN + "Arena " + arena + ", fighter spot " + args[1] + " saved.");
            return true;
        }

        if (first.equals("leave")) {
            if (!leaveQueue(player, true)) player.sendMessage(ChatColor.GRAY + "You aren't in a queue.");
            return true;
        }

        if (first.equals("accept")) {
            UUID challengerId = requests.remove(player.getUniqueId());
            Long when = requestTime.remove(player.getUniqueId());
            Player challenger = challengerId == null ? null : Bukkit.getPlayer(challengerId);
            if (challenger == null || when == null || System.currentTimeMillis() - when > REQUEST_MILLIS) {
                player.sendMessage(ChatColor.RED + "You have no duel request.");
                return true;
            }
            String arena = freeArena(challengerId, player.getUniqueId());
            if (arena == null) {
                player.sendMessage(ChatColor.RED + "Every arena is busy or none is set up. Try again in a moment.");
                return true;
            }
            String mode = pendingMode.remove(player.getUniqueId());
            begin(challenger, player, mode, arena);
            return true;
        }

        if (first.equals("deny")) {
            UUID challengerId = requests.remove(player.getUniqueId());
            requestTime.remove(player.getUniqueId());
            pendingMode.remove(player.getUniqueId());
            Player challenger = challengerId == null ? null : Bukkit.getPlayer(challengerId);
            player.sendMessage(ChatColor.GRAY + "Duel request denied.");
            if (challenger != null) challenger.sendMessage(ChatColor.GRAY + player.getName() + " denied your duel.");
            return true;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            player.sendMessage(ChatColor.RED + "That player isn't online.");
            return true;
        }
        if (target.equals(player)) {
            player.sendMessage(ChatColor.RED + "You can't duel yourself.");
            return true;
        }
        if (duels.containsKey(player.getUniqueId()) || duels.containsKey(target.getUniqueId())) {
            player.sendMessage(ChatColor.RED + "One of you is already in a duel.");
            return true;
        }
        if (!plugin.setting(target.getUniqueId(), "requests", true)) {
            player.sendMessage(ChatColor.RED + target.getName() + " isn't accepting duel requests.");
            return true;
        }
        if (args.length > 1) {
            String mode = null;
            if ("nethpot".equalsIgnoreCase(args[1])) mode = "NethOP";
            for (String m : Kits.MODES) if (m.equalsIgnoreCase(args[1])) mode = m;
            if (mode == null) {
                player.sendMessage(ChatColor.RED + "Unknown mode. Use one of: " + String.join(", ", Kits.MODES));
                return true;
            }
            sendRequest(player, target, mode);
        } else if (lobby != null) {
            lobby.openChallengeMenu(player, target);   // pick the kit in a menu
        } else {
            sendRequest(player, target, null);
        }
        return true;
    }

    /** Sends the challenge. mode == null means everyone fights with their own gear. */
    public void sendRequest(Player player, Player target, String mode) {
        if (duels.containsKey(player.getUniqueId()) || duels.containsKey(target.getUniqueId())) {
            player.sendMessage(ChatColor.RED + "One of you is already in a duel.");
            return;
        }
        if (arenaIds().isEmpty()) {
            player.sendMessage(ChatColor.RED + "The duel arena isn't set up yet. Ask an admin.");
            return;
        }
        requests.put(target.getUniqueId(), player.getUniqueId());
        requestTime.put(target.getUniqueId(), System.currentTimeMillis());
        if (mode != null) pendingMode.put(target.getUniqueId(), mode); else pendingMode.remove(target.getUniqueId());
        String what = mode == null ? " (own gear)" : " (" + mode + " kit)";
        player.sendMessage(c("&7Duel request sent to &6" + target.getName() + "&7" + what + "."));
        target.sendMessage(c("&6" + player.getName() + " &7challenged you to a duel" + what + ". "
                + "Type &a/duel accept &7or &c/duel deny &7(30 seconds)."));
    }

    private final Map<UUID, String> pendingMode = new HashMap<>();

    // ---------------- running a duel ----------------
    private final Map<UUID, org.bukkit.GameMode> previousModes = new HashMap<>();

    private void restoreMode(Player p) {
        org.bukkit.GameMode old = previousModes.remove(p.getUniqueId());
        if (old != null && old != p.getGameMode()) p.setGameMode(old);
    }

    private void begin(Player a, Player b, String mode, String arena) {
        if (back.containsKey(a.getUniqueId()) || back.containsKey(b.getUniqueId())) {
            a.sendMessage(ChatColor.RED + "Wait until both players have returned from the previous duel.");
            b.sendMessage(ChatColor.RED + "Wait until both players have returned from the previous duel.");
            return;
        }
        Location one = spawn(arena, 1);
        Location two = spawn(arena, 2);
        if (one == null || two == null) {
            a.sendMessage(ChatColor.RED + "The arena isn't set up.");
            b.sendMessage(ChatColor.RED + "The arena isn't set up.");
            return;
        }
        leaveQueue(a, false);
        leaveQueue(b, false);
        Duel duel = new Duel();
        duel.a = a.getUniqueId();
        duel.b = b.getUniqueId();
        duel.arena = arena;
        duel.mode = mode;
        duels.put(duel.a, duel);
        duels.put(duel.b, duel);
        busyArenas.add(arena);
        if (lobby != null) lobby.refreshVisibility();
        for (Player p : new Player[]{a, b}) {
            p.sendMessage(ChatColor.GOLD + "Map: " + mapName(arena));
            back.put(p.getUniqueId(), p.getLocation());
            previousModes.put(p.getUniqueId(), p.getGameMode());
            p.setGameMode(org.bukkit.GameMode.SURVIVAL);
            if (mode != null) {
                savedInventory.put(p.getUniqueId(), p.getInventory().getContents());
                savedArmor.put(p.getUniqueId(), p.getInventory().getArmorContents());
                giveKit(p, mode);
            }
            p.closeInventory();
            p.setHealth(p.getMaxHealth());
            p.setFoodLevel(20);
            p.setFireTicks(0);
        }
        a.teleport(one);
        b.teleport(two);
        String message = c("&6Duel: &e" + a.getName() + " &7vs &e" + b.getName()
                + (mode == null ? "" : " &7(" + mode + ")") + " &7- fight!");
        a.sendMessage(message);
        b.sendMessage(message);
    }

    public void giveKit(Player player, String mode) {
        Kits.Kit kit = Kits.get(mode);
        if (kit == null) return;
        player.getInventory().clear();
        player.getInventory().setArmorContents(Kits.armorOf(kit));
        List<Integer> layout = plugin.layout(player.getUniqueId(), mode);
        for (int i = 0; i < kit.items.size() && i < 36; i++) {
            int slot = (layout != null && i < layout.size() && layout.get(i) >= 0 && layout.get(i) < 36)
                    ? layout.get(i) : i;
            player.getInventory().setItem(slot, kit.items.get(i).build());
        }
        if (kit.offhand != null) player.getInventory().setItemInOffHand(kit.offhand.build());
    }

    /** Everybody ends up at spawn with their normal stuff, winner or not. */
    private void toSpawn(Player p) {
        p.setHealth(p.getMaxHealth());
        p.setFoodLevel(20);
        p.setFireTicks(0);
        ItemStack[] items = savedInventory.remove(p.getUniqueId());
        ItemStack[] armor = savedArmor.remove(p.getUniqueId());
        Location home = back.remove(p.getUniqueId());
        restoreMode(p);
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            if (items != null) p.getInventory().setContents(items);
            if (armor != null) p.getInventory().setArmorContents(armor);
            if (home != null) p.teleport(home);
            return;
        }
        if (lobby != null && lobby.enabled()) {
            lobby.sendToLobby(p);
            return;
        }
        if (items != null) p.getInventory().setContents(items);
        if (armor != null) p.getInventory().setArmorContents(armor);
        if (home != null) p.teleport(home);
    }

    private void end(Duel duel, Player winner, Player loser) {
        duels.remove(duel.a);
        duels.remove(duel.b);
        busyArenas.remove(duel.arena);
        if (winner != null) {   // wins and win streaks for the scoreboard
            UUID loserId = duel.a.equals(winner.getUniqueId()) ? duel.b : duel.a;
            plugin.recordWin(winner.getUniqueId());
            plugin.recordLoss(loserId);
        }
        if (winner != null && loser != null) {
            Bukkit.broadcastMessage(c("&6" + winner.getName() + " &7won a duel against &6" + loser.getName() + "&7."));
        }
        if (winner != null) {
            final UUID id = winner.getUniqueId();
            winner.sendMessage(c("&aYou won! Back to spawn in 3 seconds."));
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player again = Bukkit.getPlayer(id);
                if (again != null && !duels.containsKey(id)) toSpawn(again);
            }, 60L);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player loser = event.getEntity();
        Duel duel = duels.get(loser.getUniqueId());
        if (duel == null) return;
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        UUID other = duel.a.equals(loser.getUniqueId()) ? duel.b : duel.a;
        end(duel, Bukkit.getPlayer(other), loser);
        // skip the death screen: respawn right away and send the loser to spawn
        final UUID id = loser.getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.spigot().respawn();
        });
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (!back.containsKey(p.getUniqueId()) && !savedInventory.containsKey(p.getUniqueId())) return;
        if (lobby != null && lobby.enabled() && lobby.spawn() != null) event.setRespawnLocation(lobby.spawn());
        else if (back.get(p.getUniqueId()) != null) event.setRespawnLocation(back.get(p.getUniqueId()));
        final UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player again = Bukkit.getPlayer(id);
            if (again != null && !duels.containsKey(id)) toSpawn(again);
        }, 2L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player quitter = event.getPlayer();
        requests.remove(quitter.getUniqueId());
        leaveQueue(quitter, false);
        Duel duel = duels.get(quitter.getUniqueId());
        if (duel == null && !back.containsKey(quitter.getUniqueId())) return;
        restoreMode(quitter);
        UUID other = duel == null ? null : duel.a.equals(quitter.getUniqueId()) ? duel.b : duel.a;
        Player winner = other == null ? null : Bukkit.getPlayer(other);
        if (winner != null) winner.sendMessage(c("&7" + quitter.getName() + " left, you win the duel."));
        // give the leaver their own stuff back before the server saves them
        ItemStack[] items = savedInventory.remove(quitter.getUniqueId());
        ItemStack[] armor = savedArmor.remove(quitter.getUniqueId());
        if (items != null) quitter.getInventory().setContents(items);
        if (armor != null) quitter.getInventory().setArmorContents(armor);
        Location home = back.remove(quitter.getUniqueId());
        if (home != null) quitter.teleport(home);
        if (duel != null) end(duel, winner, null);
    }
}
