package gg.heartfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Chat bots: they "join", "leave" and talk in chat with a random rank each.
 * They live in chat / tab counts only (no bodies in the world) and never affect the heart pool.
 */
final class Bots implements CommandExecutor {

    private record Rank(String name, NamedTextColor color, int weight) { }

    private record Bot(String name, Rank rank) { }

    private final Heartfall plugin;
    private final List<Bot> bots = new ArrayList<>();
    private final Random rnd = new Random();

    Bots(Heartfall plugin) {
        this.plugin = plugin;
    }

    int count() {
        return bots.size();
    }

    void start() {
        spawn(plugin.getConfig().getInt("bots.auto-spawn", 6), false);
        long every = Math.max(1, plugin.getConfig().getLong("bots.chat-interval-seconds", 5)) * 20L;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, every, every);
    }

    // ---------------------------------------------------------------- data

    private List<Rank> ranks() {
        List<Rank> out = new ArrayList<>();
        for (String line : plugin.getConfig().getStringList("bots.ranks")) {
            String[] p = line.split(":");
            if (p.length < 2) continue;
            NamedTextColor color = NamedTextColor.NAMES.value(p[1].trim().toLowerCase());
            int weight = 10;
            if (p.length > 2) {
                try { weight = Integer.parseInt(p[2].trim()); } catch (NumberFormatException ignored) { }
            }
            out.add(new Rank(p[0].trim(), color == null ? NamedTextColor.WHITE : color, Math.max(1, weight)));
        }
        if (out.isEmpty()) out.add(new Rank("Survivor", NamedTextColor.GRAY, 1));
        return out;
    }

    private Rank pickRank() {
        List<Rank> all = ranks();
        int total = 0;
        for (Rank r : all) total += r.weight();
        int roll = rnd.nextInt(total);
        for (Rank r : all) {
            roll -= r.weight();
            if (roll < 0) return r;
        }
        return all.get(0);
    }

    private String freshName() {
        List<String> pool = new ArrayList<>(plugin.getConfig().getStringList("bots.names"));
        Collections.shuffle(pool, rnd);
        for (String n : pool) {
            if (!nameTaken(n)) return n;
        }
        String n;
        do {
            n = "Player" + (1000 + rnd.nextInt(9000));
        } while (nameTaken(n));
        return n;
    }

    private boolean nameTaken(String n) {
        for (Bot b : bots) if (b.name().equalsIgnoreCase(n)) return true;
        for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().equalsIgnoreCase(n)) return true;
        return false;
    }

    private String pickMessage() {
        List<String> list = plugin.inLastStand()
                ? plugin.getConfig().getStringList("bots.last-stand-messages")
                : plugin.getConfig().getStringList("bots.messages");
        if (list.isEmpty()) return null;
        return list.get(rnd.nextInt(list.size())).replace("{hearts}", String.valueOf(plugin.hearts()));
    }

    // ---------------------------------------------------------------- display

    private Component tag() {
        String t = plugin.getConfig().getString("bots.tag", "[BOT]");
        return t == null || t.isBlank() ? Component.empty() : Component.text(t + " ", NamedTextColor.DARK_GRAY);
    }

    private void announceJoin(Bot b) {
        Bukkit.broadcast(Component.text("+ ", NamedTextColor.GREEN)
                .append(tag()).append(Component.text(b.name(), NamedTextColor.GRAY)));
    }

    private void announceLeave(Bot b) {
        Bukkit.broadcast(Component.text("- ", NamedTextColor.RED)
                .append(tag()).append(Component.text(b.name(), NamedTextColor.GRAY)));
    }

    private void say(Bot b, String msg) {
        Bukkit.broadcast(Component.empty()
                .append(tag())
                .append(Component.text("[" + b.rank().name() + "] ", b.rank().color()))
                .append(Component.text(b.name(), NamedTextColor.WHITE))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(Component.text(msg, NamedTextColor.GRAY)));
    }

    // ---------------------------------------------------------------- behaviour

    void spawn(int n, boolean announce) {
        int max = plugin.getConfig().getInt("bots.max", 40);
        for (int i = 0; i < n && bots.size() < max; i++) {
            Bot b = new Bot(freshName(), pickRank());
            bots.add(b);
            if (announce) announceJoin(b);
        }
    }

    private void tick() {
        if (bots.isEmpty() || Bukkit.getOnlinePlayers().isEmpty() || plugin.isEnded()) return;

        if (rnd.nextDouble() < plugin.getConfig().getDouble("bots.churn-chance", 0.04)) {
            Bot gone = bots.remove(rnd.nextInt(bots.size()));
            announceLeave(gone);
            spawn(1, true);
        }
        if (rnd.nextDouble() < plugin.getConfig().getDouble("bots.chat-chance", 0.5)) {
            String msg = pickMessage();
            if (msg != null) say(bots.get(rnd.nextInt(bots.size())), msg);
        }
    }

    // ---------------------------------------------------------------- /bots

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!s.hasPermission("heartfall.admin")) {
            s.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
            return true;
        }
        if (a.length == 0) {
            s.sendMessage(Component.text("Usage: /bots <spawn [n]|clear|list>", NamedTextColor.RED));
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "spawn" -> {
                int n = 1;
                if (a.length > 1) {
                    try { n = Integer.parseInt(a[1]); } catch (NumberFormatException ex) {
                        s.sendMessage(Component.text("Amount must be a number.", NamedTextColor.RED));
                        return true;
                    }
                }
                int before = bots.size();
                spawn(n, true);
                s.sendMessage(Component.text("Spawned " + (bots.size() - before) + " bots (" + bots.size() + " total).", NamedTextColor.GREEN));
            }
            case "clear" -> {
                int n = bots.size();
                for (Bot b : new ArrayList<>(bots)) announceLeave(b);
                bots.clear();
                s.sendMessage(Component.text("Removed " + n + " bots.", NamedTextColor.GREEN));
            }
            case "list" -> {
                if (bots.isEmpty()) s.sendMessage(Component.text("No bots right now.", NamedTextColor.GRAY));
                for (Bot b : bots) {
                    s.sendMessage(Component.text("[" + b.rank().name() + "] ", b.rank().color())
                            .append(Component.text(b.name(), NamedTextColor.WHITE)));
                }
            }
            default -> s.sendMessage(Component.text("Usage: /bots <spawn [n]|clear|list>", NamedTextColor.RED));
        }
        return true;
    }
}
