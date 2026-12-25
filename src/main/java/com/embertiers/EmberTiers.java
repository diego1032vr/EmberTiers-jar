package com.embertiers;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class EmberTiers extends JavaPlugin implements Listener, CommandExecutor {

    // must match POINTS in tier_bot.py
    private static final Map<String, Double> POINTS = new HashMap<>();
    static {
        String[] names = {"HT1", "MT1", "LT1", "HT2", "MT2", "LT2", "HT3", "MT3", "LT3",
                          "HT4", "MT4", "LT4", "HT5", "MT5", "LT5"};
        double[] pts = {60, 52, 45, 30, 25, 20, 10, 8, 6, 4, 3.5, 3, 2, 1.5, 1};
        for (int i = 0; i < names.length; i++) POINTS.put(names[i], pts[i]);
    }

    /** One ranked player as read from the website. */
    static final class Entry {
        String ign;
        String region;
        Map<String, String> tiers = new LinkedHashMap<>();
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile Map<String, Entry> players = new HashMap<>();

    // per-player settings and kit layouts, saved in players.yml
    private File dataFile;
    private YamlConfiguration data;
    DuelManager duels;
    LobbyManager lobby;
    StaffMode staffMode;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("tier") != null) getCommand("tier").setExecutor(this);
        dataFile = new File(getDataFolder(), "players.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        duels = new DuelManager(this);
        staffMode = new StaffMode(this);
        getServer().getPluginManager().registerEvents(staffMode, this);
        getCommand("staffmode").setExecutor(staffMode);
        for (String name : new String[]{"setting", "staffmode"})
            getCommand(name).setTabCompleter((sender, command, alias, args) -> java.util.List.of());
        lobby = new LobbyManager(this, duels);
        getCommand("party").setTabCompleter(lobby::partySuggestions);
        for (String cmd : new String[]{"spawn", "queue", "setting"}) {
            getCommand(cmd).setExecutor(lobby);
        }
        getCommand("queue").setTabCompleter((sender, command, alias, args) ->
            args.length == 1 ? java.util.Arrays.stream(Kits.MODES)
              .filter(m -> m.regionMatches(true, 0, args[0], 0, args[0].length())).toList()
              : java.util.List.of());
        ScoreboardManager board = new ScoreboardManager(this, duels);
        getServer().getPluginManager().registerEvents(board, this);
        getServer().getPluginManager().registerEvents(duels, this);
        getServer().getPluginManager().registerEvents(lobby, this);
        if (getCommand("duel") != null) getCommand("duel").setExecutor(duels);
        if (getCommand("leavequeue") != null) getCommand("leavequeue").setExecutor(duels);
        if (getCommand("party") != null) getCommand("party").setExecutor(lobby);

        long period = Math.max(10, getConfig().getLong("refresh-seconds", 60)) * 20L;
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::fetch, 20L, period);

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new EmberExpansion(this).register();
            getLogger().info("PlaceholderAPI found, placeholders are on.");
        }
    }

    // ---------------- profile numbers for the scoreboard ----------------
    String regionOf(String name) {
        Entry entry = entryOf(name);
        return entry == null ? null : entry.region;
    }

    double totalPoints(String name) {
        Entry entry = entryOf(name);
        double sum = 0;
        if (entry != null) for (String tier : entry.tiers.values()) sum += POINTS.getOrDefault(tier, 0.0);
        return sum;
    }

    static String titleFor(double points) {
        if (points >= 250) return "Combat Master";
        if (points >= 100) return "Combat Ace";
        if (points >= 50) return "Combat Specialist";
        if (points >= 20) return "Combat Cadet";
        return "Combat Novice";
    }

    static String pts(double points) {
        return points == Math.rint(points) ? String.valueOf((long) points)
                : String.format(Locale.ROOT, "%.1f", points);
    }

    int stat(UUID id, String key) {
        return data.getInt(id + ".stats." + key, 0);
    }

    void recordWin(UUID id) {
        int streak = stat(id, "streak") + 1;
        data.set(id + ".stats.wins", stat(id, "wins") + 1);
        data.set(id + ".stats.streak", streak);
        if (streak > stat(id, "best")) data.set(id + ".stats.best", streak);
        saveData();
    }

    void recordLoss(UUID id) {
        data.set(id + ".stats.streak", 0);
        saveData();
    }

    // ---------------- per-player data ----------------
    boolean setting(UUID id, String key, boolean fallback) {
        return data.getBoolean(id + ".settings." + key, fallback);
    }

    void setSetting(UUID id, String key, boolean value) {
        data.set(id + ".settings." + key, value);
        saveData();
    }

    List<Integer> layout(UUID id, String mode) {
        String path = id + ".kit." + mode;
        return data.contains(path) ? data.getIntegerList(path) : null;
    }

    void setLayout(UUID id, String mode, List<Integer> slots) {
        data.set(id + ".kit." + mode, slots);
        saveData();
    }

    private void saveData() {
        try {
            getDataFolder().mkdirs();
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().warning("Couldn't save players.yml: " + e.getMessage());
        }
    }

    // ---------------- data ----------------
    private void fetch() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(getConfig().getString("api-url", "")))
                    .timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                getLogger().warning("Website answered " + response.statusCode() + ", keeping old tiers.");
                return;
            }
            Map<String, Entry> fresh = new HashMap<>();
            for (JsonElement element : JsonParser.parseString(response.body()).getAsJsonArray()) {
                JsonObject object = element.getAsJsonObject();
                Entry entry = new Entry();
                entry.ign = object.get("ign").getAsString();
                entry.region = object.has("region") ? object.get("region").getAsString() : "?";
                if (object.has("tiers")) {
                    for (Map.Entry<String, JsonElement> tier : object.getAsJsonObject("tiers").entrySet()) {
                        entry.tiers.put(tier.getKey(), tier.getValue().getAsString());
                    }
                }
                fresh.put(entry.ign.toLowerCase(Locale.ROOT), entry);
            }
            players = fresh;
            Bukkit.getScheduler().runTask(this, this::refreshTabs);
        } catch (Exception e) {
            getLogger().warning("Couldn't read tiers: " + e.getMessage());
        }
    }

    private void refreshTabs() {
        for (Player player : Bukkit.getOnlinePlayers()) updateTab(player);
    }

    Entry entryOf(String name) {
        return players.get(name.toLowerCase(Locale.ROOT));
    }

    /** {mode, tier} to show for this name, or null when the player has no tier. */
    String[] shown(String name) {
        Entry entry = entryOf(name);
        if (entry == null || entry.tiers.isEmpty()) return null;
        String want = getConfig().getString("show-mode", "best");
        if (!want.equalsIgnoreCase("best")) {
            for (Map.Entry<String, String> tier : entry.tiers.entrySet()) {
                if (tier.getKey().equalsIgnoreCase(want)) return new String[]{tier.getKey(), tier.getValue()};
            }
            return null;
        }
        String[] best = null;
        double bestPoints = -1;
        for (Map.Entry<String, String> tier : entry.tiers.entrySet()) {
            double points = POINTS.getOrDefault(tier.getValue(), 0.0);
            if (points > bestPoints) {
                bestPoints = points;
                best = new String[]{tier.getKey(), tier.getValue()};
            }
        }
        return best;
    }

    static String colorOf(String tier) {
        if (tier.length() < 3) return "&7";
        switch (tier.charAt(2)) {
            case '1': return "&6";
            case '2': return "&e";
            case '3': return "&a";
            case '4': return "&b";
            default: return "&7";
        }
    }

    static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    String prefixFor(String name) {
        String[] shown = shown(name);
        if (shown == null) return color(getConfig().getString("unranked-prefix", ""));
        return color(getConfig().getString("prefix-format", "[%tier%] ")
                .replace("%color%", colorOf(shown[1]))
                .replace("%tier%", shown[1])
                .replace("%mode%", shown[0]));
    }

    @Override
    public void onDisable() {
        if (staffMode != null)
            for (Player p : getServer().getOnlinePlayers()) staffMode.onShutdown(p);
    }

    void updateTab(Player player) {
        if (!getConfig().getBoolean("tab-prefix", true)) return;
        player.setPlayerListName(setting(player.getUniqueId(), "tab", true)
                ? prefixFor(player.getName()) + player.getName() : null);
    }

    // ---------------- events ----------------
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        updateTab(player);
        String message = getConfig().getString("join-message", "");
        String[] shown = shown(player.getName());
        if (!message.isEmpty() && shown != null) {
            event.setJoinMessage(color(message
                    .replace("%player%", player.getName())
                    .replace("%color%", colorOf(shown[1]))
                    .replace("%mode%", shown[0])
                    .replace("%tier%", shown[1])));
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        if (!getConfig().getBoolean("chat-prefix", true)) return;
        if (!setting(event.getPlayer().getUniqueId(), "chat", true)) return;
        // % has a special meaning in chat formats
        event.setFormat(prefixFor(event.getPlayer().getName()).replace("%", "%%") + event.getFormat());
    }

    // ---------------- /tier ----------------
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("embertiers.reload")) {
                sender.sendMessage(ChatColor.RED + "You can't do that.");
                return true;
            }
            reloadConfig();
            Bukkit.getScheduler().runTaskAsynchronously(this, this::fetch);
            sender.sendMessage(ChatColor.GREEN + "Reloading tiers.");
            return true;
        }
        String name = args.length > 0 ? args[0] : sender.getName();
        Entry entry = entryOf(name);
        if (entry == null || entry.tiers.isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + name + " has no tiers yet.");
            return true;
        }
        sender.sendMessage(color("&6" + entry.ign + " &7(" + entry.region + ")"));
        for (Map.Entry<String, String> tier : entry.tiers.entrySet()) {
            sender.sendMessage(color("&7" + tier.getKey() + ": " + colorOf(tier.getValue()) + tier.getValue()));
        }
        return true;
    }
}
