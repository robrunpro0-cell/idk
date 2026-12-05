package gg.heartfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HEARTFALL: one shared heart pool. Every death costs everyone. */
public final class Heartfall extends JavaPlugin implements Listener, CommandExecutor {

    private int hearts;
    private int maxHearts;
    private boolean ended;
    private boolean lastStandAnnounced;

    private final Set<String> seen = new HashSet<>();
    private final Map<UUID, Integer> costs = new HashMap<>();
    private final Map<UUID, Long> lastDeath = new HashMap<>();
    private final Map<UUID, Long> combatTag = new HashMap<>();

    private BossBar bar;
    private File dataFile;
    private Hub hub;
    private Hud hud;
    private Bots bots;

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        load();

        hub = new Hub(this);
        hud = new Hud(this);
        bots = new Bots(this);

        bar = Bukkit.createBossBar("", BarColor.GREEN, BarStyle.SEGMENTED_10);
        for (Player p : Bukkit.getOnlinePlayers()) track(p);
        refreshBar();

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(hub, this);
        getServer().getPluginManager().registerEvents(hud, this);

        bind("hearts", this);
        bind("hub", hub);
        bind("play", hub);
        bind("heartfall", hub);
        bind("bots", bots);

        hub.start();
        hud.start();
        bots.start();
    }

    @Override
    public void onDisable() {
        save();
        if (bar != null) bar.removeAll();
    }

    private void bind(String name, CommandExecutor ex) {
        var cmd = getCommand(name);
        if (cmd != null) cmd.setExecutor(ex);
    }

    // ---------------------------------------------------------------- public state (used by Hub / Hud)

    int hearts() { return hearts; }
    int maxHearts() { return maxHearts; }
    boolean isEnded() { return ended; }
    boolean inLastStand() { return lastStand(); }
    int botCount() { return bots == null ? 0 : bots.count(); }

    String topLiability() {
        UUID best = null;
        int bestValue = 0;
        for (Map.Entry<UUID, Integer> e : costs.entrySet()) {
            if (e.getValue() > bestValue) { best = e.getKey(); bestValue = e.getValue(); }
        }
        if (best == null) return "nobody yet";
        String name = Bukkit.getOfflinePlayer(best).getName();
        return (name == null ? "???" : name) + " (" + bestValue + ")";
    }

    private boolean inHub(Player p) {
        return hub != null && hub.inHub(p.getWorld());
    }

    // ---------------------------------------------------------------- persistence

    private void load() {
        int start = getConfig().getInt("start-hearts", 30);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        hearts = y.getInt("hearts", start);
        maxHearts = y.getInt("max", start);
        ended = y.getBoolean("ended", false);
        seen.addAll(y.getStringList("seen"));
        ConfigurationSection sec = y.getConfigurationSection("costs");
        if (sec != null) {
            for (String k : sec.getKeys(false)) {
                try { costs.put(UUID.fromString(k), sec.getInt(k)); } catch (IllegalArgumentException ignored) { }
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("hearts", hearts);
        y.set("max", maxHearts);
        y.set("ended", ended);
        y.set("seen", new ArrayList<>(seen));
        for (Map.Entry<UUID, Integer> e : costs.entrySet()) y.set("costs." + e.getKey(), e.getValue());
        try {
            getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("Could not save data.yml: " + ex.getMessage());
        }
    }

    // ---------------------------------------------------------------- core logic

    private void track(Player p) {
        bar.addPlayer(p);
        if (seen.add(p.getUniqueId().toString())) {
            int add = getConfig().getInt("hearts-per-new-player", 2);
            hearts += add;
            maxHearts += add;
            save();
        }
        if (ended && !inHub(p)) p.setGameMode(GameMode.SPECTATOR);
    }

    private int threshold() {
        return getConfig().getInt("last-stand-threshold", 5);
    }

    private boolean lastStand() {
        return !ended && hearts > 0 && hearts <= threshold();
    }

    private void applyDeath(Player p) {
        if (ended) return;
        long now = System.currentTimeMillis();
        long cooldown = getConfig().getLong("death-cooldown-seconds", 30) * 1000L;
        Long last = lastDeath.put(p.getUniqueId(), now);
        if (last != null && now - last < cooldown) {
            p.sendMessage(Component.text("Back-to-back death: no extra heart lost.", NamedTextColor.GRAY));
            return;
        }

        hearts = Math.max(0, hearts - 1);
        costs.merge(p.getUniqueId(), 1, Integer::sum);
        announceDeath(p);

        if (hearts <= 0) {
            endSeason(p);
        } else if (lastStand() && !lastStandAnnounced) {
            lastStandAnnounced = true;
            Bukkit.broadcast(Component.text("LAST STAND! PvP is off. Everyone survives together.", NamedTextColor.RED));
        }
        refreshBar();
        save();
    }

    private void announceDeath(Player p) {
        Title t = Title.title(
                Component.text("\u2620 " + p.getName(), NamedTextColor.RED),
                Component.text(hearts + " hearts remain", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(500)));
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.showTitle(t);
            o.playSound(o.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f, 0.8f);
        }
    }

    private void endSeason(Player last) {
        ended = true;
        String who = last == null ? "unknown" : last.getName();
        Title t = Title.title(
                Component.text("THE HEART IS EMPTY", NamedTextColor.DARK_RED),
                Component.text("Last to fall: " + who, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(1)));
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.showTitle(t);
            if (!inHub(o)) o.setGameMode(GameMode.SPECTATOR);
        }
        Bukkit.broadcast(Component.text("The season is over. Last to fall: " + who, NamedTextColor.DARK_RED));
        save();
    }

    private void refreshBar() {
        if (hearts > threshold()) lastStandAnnounced = false;
        double prog = maxHearts <= 0 ? 0 : Math.max(0, Math.min(1.0, (double) hearts / maxHearts));
        bar.setProgress(prog);
        bar.setColor(hearts <= threshold() ? BarColor.RED : (prog < 0.5 ? BarColor.YELLOW : BarColor.GREEN));
        bar.setTitle("\u2764 Shared Hearts: " + hearts + " / " + maxHearts + (lastStand() ? "  - LAST STAND" : ""));
    }

    // ---------------------------------------------------------------- events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        track(e.getPlayer());
        refreshBar();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        bar.removePlayer(p);
        Long tagged = combatTag.remove(p.getUniqueId());
        if (tagged != null
                && System.currentTimeMillis() - tagged < 10_000
                && getConfig().getBoolean("combat-log-counts-as-death", true)) {
            applyDeath(p);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        applyDeath(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        if (lastStand() && e.getDamager() instanceof Player) {
            e.setCancelled(true);
            return;
        }
        combatTag.put(victim.getUniqueId(), System.currentTimeMillis());
    }

    // ---------------------------------------------------------------- /hearts

    private boolean admin(CommandSender s) {
        if (s.hasPermission("heartfall.admin")) return true;
        s.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
        return false;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 0) {
            s.sendMessage(Component.text("\u2764 Shared hearts: " + hearts + " / " + maxHearts, NamedTextColor.RED));
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "blame" -> {
                List<Map.Entry<UUID, Integer>> top = new ArrayList<>(costs.entrySet());
                top.sort((x, y) -> y.getValue() - x.getValue());
                s.sendMessage(Component.text("--- Liability Board ---", NamedTextColor.GOLD));
                int n = Math.min(5, top.size());
                if (n == 0) s.sendMessage(Component.text("Nobody has died yet. Suspicious.", NamedTextColor.GRAY));
                for (int i = 0; i < n; i++) {
                    String name = Bukkit.getOfflinePlayer(top.get(i).getKey()).getName();
                    s.sendMessage(Component.text((i + 1) + ". " + (name == null ? "???" : name)
                            + " - " + top.get(i).getValue() + " hearts lost", NamedTextColor.YELLOW));
                }
            }
            case "add", "remove", "set" -> {
                if (!admin(s)) return true;
                if (a.length < 2) { s.sendMessage(Component.text("Usage: /hearts " + a[0] + " <amount>", NamedTextColor.RED)); return true; }
                int n;
                try { n = Integer.parseInt(a[1]); } catch (NumberFormatException ex) {
                    s.sendMessage(Component.text("Amount must be a number.", NamedTextColor.RED));
                    return true;
                }
                switch (a[0].toLowerCase()) {
                    case "add" -> hearts = Math.min(maxHearts, hearts + n);
                    case "remove" -> hearts = Math.max(0, hearts - n);
                    default -> hearts = Math.max(0, Math.min(maxHearts, n));
                }
                if (hearts == 0 && !ended) endSeason(null);
                refreshBar();
                save();
                s.sendMessage(Component.text("Hearts now " + hearts + " / " + maxHearts, NamedTextColor.GREEN));
            }
            case "newseason" -> {
                if (!admin(s)) return true;
                int start = getConfig().getInt("start-hearts", 30);
                ended = false;
                lastStandAnnounced = false;
                seen.clear();
                costs.clear();
                lastDeath.clear();
                hearts = start;
                maxHearts = start;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!inHub(p)) p.setGameMode(GameMode.SURVIVAL);
                    track(p);
                }
                refreshBar();
                save();
                Bukkit.broadcast(Component.text("A new season begins. " + hearts + " hearts. Don't waste them.", NamedTextColor.GREEN));
            }
            default -> s.sendMessage(Component.text("Usage: /hearts [blame|add|remove|set|newseason]", NamedTextColor.RED));
        }
        return true;
    }
}
