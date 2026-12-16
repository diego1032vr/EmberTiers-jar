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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** /duel <player>, /duel accept, /duel deny, /duel setspawn <1|2>. */
public class DuelManager implements Listener, CommandExecutor {
    private static final long REQUEST_MILLIS = 30_000;

    private final EmberTiers plugin;
    /** target -> challenger */
    private final Map<UUID, UUID> requests = new HashMap<>();
    private final Map<UUID, Long> requestTime = new HashMap<>();
    /** player -> opponent while a duel is running */
    private final Map<UUID, UUID> fighting = new HashMap<>();
    /** where to send a player back to after the duel */
    private final Map<UUID, Location> back = new HashMap<>();

    public DuelManager(EmberTiers plugin) {
        this.plugin = plugin;
    }

    private static String c(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    // ---------------- arena ----------------
    private Location spawn(int number) {
        String path = "duel.spawn" + number + ".";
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

    private void saveSpawn(int number, Location at) {
        String path = "duel.spawn" + number + ".";
        plugin.getConfig().set(path + "world", at.getWorld().getName());
        plugin.getConfig().set(path + "x", at.getX());
        plugin.getConfig().set(path + "y", at.getY());
        plugin.getConfig().set(path + "z", at.getZ());
        plugin.getConfig().set(path + "yaw", (double) at.getYaw());
        plugin.getConfig().set(path + "pitch", (double) at.getPitch());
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
        if (args.length == 0) {
            player.sendMessage(c("&6Duel &7- /duel <player>, /duel accept, /duel deny"));
            return true;
        }
        String first = args[0].toLowerCase();

        if (first.equals("setspawn")) {
            if (!player.hasPermission("embertiers.admin")) {
                player.sendMessage(ChatColor.RED + "You can't do that.");
                return true;
            }
            if (args.length < 2 || !(args[1].equals("1") || args[1].equals("2"))) {
                player.sendMessage(ChatColor.RED + "Use /duel setspawn 1 or /duel setspawn 2 where you stand.");
                return true;
            }
            saveSpawn(Integer.parseInt(args[1]), player.getLocation());
            player.sendMessage(ChatColor.GREEN + "Duel spawn " + args[1] + " saved.");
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
            start(challenger, player);
            return true;
        }

        if (first.equals("deny")) {
            UUID challengerId = requests.remove(player.getUniqueId());
            requestTime.remove(player.getUniqueId());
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
        if (fighting.containsKey(player.getUniqueId()) || fighting.containsKey(target.getUniqueId())) {
            player.sendMessage(ChatColor.RED + "One of you is already in a duel.");
            return true;
        }
        if (spawn(1) == null || spawn(2) == null) {
            player.sendMessage(ChatColor.RED + "The duel arena isn't set up yet. Ask an admin.");
            return true;
        }
        requests.put(target.getUniqueId(), player.getUniqueId());
        requestTime.put(target.getUniqueId(), System.currentTimeMillis());
        player.sendMessage(c("&7Duel request sent to &6" + target.getName() + "&7."));
        target.sendMessage(c("&6" + player.getName() + " &7challenged you to a duel. "
                + "Type &a/duel accept &7or &c/duel deny &7(30 seconds)."));
        return true;
    }

    // ---------------- running a duel ----------------
    private void start(Player a, Player b) {
        Location one = spawn(1);
        Location two = spawn(2);
        if (one == null || two == null) {
            a.sendMessage(ChatColor.RED + "The duel arena isn't set up yet.");
            return;
        }
        back.put(a.getUniqueId(), a.getLocation());
        back.put(b.getUniqueId(), b.getLocation());
        fighting.put(a.getUniqueId(), b.getUniqueId());
        fighting.put(b.getUniqueId(), a.getUniqueId());
        for (Player p : new Player[]{a, b}) {
            p.setHealth(p.getMaxHealth());
            p.setFoodLevel(20);
            p.setFireTicks(0);
        }
        a.teleport(one);
        b.teleport(two);
        String message = c("&6Duel: &e" + a.getName() + " &7vs &e" + b.getName() + " &7- fight!");
        a.sendMessage(message);
        b.sendMessage(message);
    }

    private void finish(Player winner, Player loser) {
        fighting.remove(winner.getUniqueId());
        fighting.remove(loser.getUniqueId());
        Bukkit.broadcastMessage(c("&6" + winner.getName() + " &7won a duel against &6" + loser.getName() + "&7."));
        winner.setHealth(winner.getMaxHealth());
        winner.setFoodLevel(20);
        Location home = back.remove(winner.getUniqueId());
        if (home != null) winner.teleport(home);
        // the loser is sent back when they respawn (see onRespawn)
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player loser = event.getEntity();
        UUID opponentId = fighting.get(loser.getUniqueId());
        if (opponentId == null) return;
        // nobody loses items or levels in a duel
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        Player winner = Bukkit.getPlayer(opponentId);
        if (winner == null) {
            fighting.remove(loser.getUniqueId());
            return;
        }
        finish(winner, loser);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Location home = back.remove(event.getPlayer().getUniqueId());
        if (home != null) event.setRespawnLocation(home);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player quitter = event.getPlayer();
        requests.remove(quitter.getUniqueId());
        UUID opponentId = fighting.get(quitter.getUniqueId());
        if (opponentId == null) return;
        Player winner = Bukkit.getPlayer(opponentId);
        fighting.remove(quitter.getUniqueId());
        back.remove(quitter.getUniqueId());
        if (winner != null) {
            fighting.remove(winner.getUniqueId());
            winner.sendMessage(c("&7" + quitter.getName() + " left, you win the duel."));
            Location home = back.remove(winner.getUniqueId());
            if (home != null) winner.teleport(home);
        }
    }
}
