package com.embertiers;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sidebar: SERVER and PROFILE panels in the lobby, DUEL and PROFILE during a fight. */
public class ScoreboardManager implements Listener {
    private final EmberTiers plugin;
    private final DuelManager duels;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, List<String>> shown = new HashMap<>();

    public ScoreboardManager(EmberTiers plugin, DuelManager duels) {
        this.plugin = plugin;
        this.duels = duels;
        Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, 20L, 20L);
    }

    private static String c(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    /** Hidden colour code at the end so two identical-looking lines are still different lines. */
    private static String unique(String line, int n) {
        return line + ChatColor.COLOR_CHAR + Integer.toHexString(n % 16);
    }

    private static String sep(int n) {
        return unique(c("&6&m                      "), n);
    }

    private void refresh() {
        if (!plugin.getConfig().getBoolean("scoreboard.enabled", true)) return;
        for (Player p : Bukkit.getOnlinePlayers()) update(p);
    }

    private List<String> lines(Player p) {
        UUID id = p.getUniqueId();
        List<String> out = new ArrayList<>();
        out.add(c("&6\u25C6 &7" + plugin.getConfig().getString("scoreboard.subtitle", "Duels + Season I") + " &6\u25C6"));
        out.add(sep(1));
        if (duels.inDuel(id)) {
            out.add(c("&6\u2694 &6&lDUEL"));
            out.add(c(" &fMode: &6" + duels.modeOf(id)));
            out.add(c(" &fOpponent: &c" + duels.opponentName(id)));
            long seconds = Math.max(0, (System.currentTimeMillis() - duels.startedAt(id)) / 1000);
            out.add(c(" &fTime: &e" + String.format("%d:%02d", seconds / 60, seconds % 60)));
            out.add(c(" &fPing: &a" + p.getPing() + "ms"));
        } else {
            String region = plugin.regionOf(p.getName());
            out.add(c("&6\u2694 &6&lSERVER"));
            out.add(c(" &fRole: &7[" + (region == null ? "-" : region) + "]"));
            out.add(c(" &fFighting: &c" + duels.fightingPlayers()));
            String queued = duels.queuedMode(id);
            out.add(c(" &fQueued: &6" + duels.queuedTotal() + (queued == null ? "" : " &7(" + queued + ")")));
        }
        out.add(sep(2));
        double points = plugin.totalPoints(p.getName());
        String[] best = plugin.shown(p.getName());
        out.add(c("&6\u263B &6&lPROFILE"));
        out.add(c(" &fTitle: &6" + EmberTiers.titleFor(points)));
        out.add(c(" &fTier: " + (best == null ? "&7UnRanked" : "&f&l" + best[1] + " &e(" + EmberTiers.pts(points) + " pts)")));
        out.add(c(" &fWins: &a" + plugin.stat(id, "wins")));
        out.add(c(" &fHighest Streak: &6" + plugin.stat(id, "best")));
        out.add(sep(3));
        out.add(c(plugin.getConfig().getString("scoreboard.footer", "&6embertiers.1032vr.workers.dev")));
        return out;
    }

    private void update(Player p) {
        Scoreboard board = boards.get(p.getUniqueId());
        if (!plugin.setting(p.getUniqueId(), "sidebar", true)) {
            if (board != null && p.getScoreboard() == board)
                p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            return;
        }
        if (board == null) {
            board = Bukkit.getScoreboardManager().getNewScoreboard();
            boards.put(p.getUniqueId(), board);
        }
        Objective objective = board.getObjective("ember");
        if (objective == null) {
            objective = board.registerNewObjective("ember", "dummy",
                    c(plugin.getConfig().getString("scoreboard.title", "&6&o&lEmber&f&o&lTiers &7Duels")));
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        }
        List<String> now = lines(p);
        List<String> before = shown.getOrDefault(p.getUniqueId(), new ArrayList<>());
        for (String old : before) if (!now.contains(old)) board.resetScores(old);
        int score = now.size();
        for (String line : now) objective.getScore(line).setScore(score--);
        shown.put(p.getUniqueId(), now);
        if (p.getScoreboard() != board) p.setScoreboard(board);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.getConfig().getBoolean("scoreboard.enabled", true)) update(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        boards.remove(event.getPlayer().getUniqueId());
        shown.remove(event.getPlayer().getUniqueId());
    }
}
