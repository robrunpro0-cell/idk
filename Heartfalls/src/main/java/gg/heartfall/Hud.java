package gg.heartfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Tab-list header/footer and the sidebar scoreboard. Refreshes every second. */
final class Hud implements Listener {

    private static final int LINES = 9;

    private final Heartfall plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();

    Hud(Heartfall plugin) {
        this.plugin = plugin;
    }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) update(p);
        }, 20L, 20L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        update(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        boards.remove(e.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- rendering

    private String name() {
        return plugin.getConfig().getString("server-name", "HEARTFALL");
    }

    private NamedTextColor heartColor() {
        if (plugin.isEnded() || plugin.inLastStand()) return NamedTextColor.RED;
        double frac = plugin.maxHearts() <= 0 ? 0 : (double) plugin.hearts() / plugin.maxHearts();
        return frac < 0.5 ? NamedTextColor.YELLOW : NamedTextColor.GREEN;
    }

    private String onlineText() {
        int bots = plugin.botCount();
        return "Online: " + Bukkit.getOnlinePlayers().size() + (bots > 0 ? " (+" + bots + " bots)" : "");
    }

    private void update(Player p) {
        updateTab(p);
        updateSidebar(p);
    }

    private void updateTab(Player p) {
        String spaced = name().chars().mapToObj(ch -> String.valueOf((char) ch)).collect(Collectors.joining(" "));
        Component header = Component.newline()
                .append(Component.text(spaced, NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.newline())
                .append(Component.text(plugin.getConfig().getString("tagline", ""), NamedTextColor.GRAY, TextDecoration.ITALIC))
                .append(Component.newline());

        Component hearts = plugin.isEnded()
                ? Component.text("\u2764 THE HEART IS EMPTY", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                : Component.text("\u2764 " + plugin.hearts() + " / " + plugin.maxHearts(), heartColor(), TextDecoration.BOLD);

        Component footer = Component.newline()
                .append(hearts)
                .append(Component.text("   \u2022   ", NamedTextColor.DARK_GRAY))
                .append(Component.text(onlineText(), NamedTextColor.GRAY))
                .append(Component.text("   \u2022   ", NamedTextColor.DARK_GRAY))
                .append(Component.text("Ping: " + p.getPing() + "ms", NamedTextColor.GRAY))
                .append(Component.newline())
                .append(Component.text(plugin.getConfig().getString("server-ip", ""), NamedTextColor.DARK_GRAY))
                .append(Component.newline());

        p.sendPlayerListHeaderAndFooter(header, footer);
    }

    private Scoreboard board(Player p) {
        return boards.computeIfAbsent(p.getUniqueId(), id -> {
            Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
            Objective obj = sb.registerNewObjective("hf", Criteria.DUMMY,
                    Component.text(name(), NamedTextColor.RED, TextDecoration.BOLD));
            obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            for (int i = 0; i < LINES; i++) {
                String entry = "\u00a7" + Integer.toHexString(i) + "\u00a7r";
                Team t = sb.registerNewTeam("l" + i);
                t.addEntry(entry);
                obj.getScore(entry).setScore(LINES - i);
            }
            return sb;
        });
    }

    private void updateSidebar(Player p) {
        Scoreboard sb = board(p);
        if (p.getScoreboard() != sb) p.setScoreboard(sb);

        Component heartLine = plugin.isEnded()
                ? Component.text("  EMPTY", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                : Component.text("  " + plugin.hearts() + " / " + plugin.maxHearts(), heartColor(), TextDecoration.BOLD);

        List<Component> lines = List.of(
                Component.empty(),
                Component.text("\u2764 Shared Hearts", NamedTextColor.GRAY),
                heartLine,
                Component.empty(),
                Component.text("\u2620 Biggest liability", NamedTextColor.GRAY),
                Component.text("  " + plugin.topLiability(), NamedTextColor.YELLOW),
                Component.empty(),
                Component.text(onlineText(), NamedTextColor.GRAY),
                Component.text(plugin.getConfig().getString("server-ip", ""), NamedTextColor.DARK_GRAY));

        for (int i = 0; i < LINES; i++) {
            Team t = sb.getTeam("l" + i);
            if (t != null) t.prefix(lines.get(i));
        }
    }
}
