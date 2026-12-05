package gg.heartfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.time.Duration;
import java.util.List;

/** Lobby hub: join teleport, protection, enter-the-world compass, /hub, /play, admin tools. */
final class Hub implements Listener, CommandExecutor {

    private final Heartfall plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey lastKey;

    Hub(Heartfall plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "hub_item");
        this.lastKey = new NamespacedKey(plugin, "last_play_location");
    }

    // ---------------------------------------------------------------- setup

    void start() {
        ensureHubLoaded();
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            World w = hubWorld();
            if (w == null) return;
            w.setTime(plugin.getConfig().getLong("hub-time", 18000));
            w.setStorm(false);
        }, 40L, 100L);
    }

    private void ensureHubLoaded() {
        String n = hubName();
        if (Bukkit.getWorld(n) != null) return;
        if (!plugin.getConfig().getBoolean("auto-load-hub-world", true)) return;
        if (new File(Bukkit.getWorldContainer(), n).isDirectory()) {
            new WorldCreator(n).generator(new HubBuilder.VoidGen()).createWorld();
        }
    }

    private String hubName() { return plugin.getConfig().getString("hub-world", "hub"); }

    private World hubWorld() { return Bukkit.getWorld(hubName()); }

    private World playWorld() { return Bukkit.getWorld(plugin.getConfig().getString("play-world", "world")); }

    boolean inHub(World w) { return w != null && w.getName().equalsIgnoreCase(hubName()); }

    private boolean isBuilder(Player p) { return p.hasPermission("heartfall.build"); }

    private Location hubSpawn() {
        World w = hubWorld();
        if (w == null) return null;
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("hub-spawn");
        if (sec == null) return w.getSpawnLocation().add(0.5, 0, 0.5);
        return new Location(w, sec.getDouble("x"), sec.getDouble("y"), sec.getDouble("z"),
                (float) sec.getDouble("yaw"), (float) sec.getDouble("pitch"));
    }

    private void saveHubSpawn(Location l) {
        plugin.getConfig().set("hub-spawn.x", l.getX());
        plugin.getConfig().set("hub-spawn.y", l.getY());
        plugin.getConfig().set("hub-spawn.z", l.getZ());
        plugin.getConfig().set("hub-spawn.yaw", (double) l.getYaw());
        plugin.getConfig().set("hub-spawn.pitch", (double) l.getPitch());
        plugin.saveConfig();
    }

    // ---------------------------------------------------------------- moving players

    private void savePlayLocation(Player p) {
        World pw = playWorld();
        if (pw == null || !p.getWorld().equals(pw)) return;
        Location l = p.getLocation();
        p.getPersistentDataContainer().set(lastKey, PersistentDataType.STRING,
                l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch());
    }

    private Location loadPlayLocation(Player p, World pw) {
        String s = p.getPersistentDataContainer().get(lastKey, PersistentDataType.STRING);
        if (s == null) return null;
        String[] a = s.split(";");
        if (a.length != 5) return null;
        try {
            return new Location(pw, Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]),
                    Float.parseFloat(a[3]), Float.parseFloat(a[4]));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    void enterHub(Player p, boolean welcome) {
        Location spawn = hubSpawn();
        if (spawn == null) {
            p.sendMessage(Component.text("The hub isn't set up yet. An admin needs to run /heartfall createhub.", NamedTextColor.RED));
            return;
        }
        savePlayLocation(p);
        p.teleport(spawn);
        if (!isBuilder(p)) p.setGameMode(GameMode.ADVENTURE);
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setFallDistance(0f);
        giveCompass(p);
        if (welcome) welcome(p);
    }

    void enterPlay(Player p) {
        World pw = playWorld();
        if (pw == null) {
            p.sendMessage(Component.text("The play world isn't loaded. Check play-world in config.yml.", NamedTextColor.RED));
            return;
        }
        removeHubItems(p);
        Location dest = loadPlayLocation(p, pw);
        p.teleport(dest != null ? dest : pw.getSpawnLocation());
        p.setGameMode(plugin.isEnded() ? GameMode.SPECTATOR : GameMode.SURVIVAL);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.7f);
        p.showTitle(Title.title(
                Component.text("THE COLLAPSE BEGINS", NamedTextColor.RED, TextDecoration.BOLD),
                Component.text(plugin.hearts() + " hearts. Don't waste them.", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(600))));
    }

    private void welcome(Player p) {
        p.showTitle(Title.title(
                Component.text(plugin.getConfig().getString("server-name", "HEARTFALL"), NamedTextColor.RED, TextDecoration.BOLD),
                Component.text(plugin.getConfig().getString("tagline", ""), NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(400), Duration.ofSeconds(3), Duration.ofSeconds(1))));
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.2f);
        p.sendMessage(Component.text("Welcome, " + p.getName() + ".", NamedTextColor.RED, TextDecoration.BOLD));
        p.sendMessage(Component.text("One heart pool. Everyone shares it. Right-click the compass to enter.", NamedTextColor.GRAY));
    }

    // ---------------------------------------------------------------- hub item

    private boolean isHubItem(ItemStack it) {
        return it != null && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    private void giveCompass(Player p) {
        for (ItemStack it : p.getInventory().getContents()) {
            if (isHubItem(it)) return;
        }
        ItemStack compass = new ItemStack(Material.COMPASS);
        ItemMeta meta = compass.getItemMeta();
        meta.displayName(Component.text("Enter the Collapse", NamedTextColor.RED, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("Right-click to drop into the world", NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        compass.setItemMeta(meta);

        ItemStack slot = p.getInventory().getItem(4);
        if (slot == null || slot.getType() == Material.AIR) p.getInventory().setItem(4, compass);
        else p.getInventory().addItem(compass);
    }

    private void removeHubItems(Player p) {
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            if (isHubItem(p.getInventory().getItem(i))) p.getInventory().setItem(i, null);
        }
    }

    // ---------------------------------------------------------------- events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        e.joinMessage(Component.text("+ ", NamedTextColor.GREEN).append(Component.text(p.getName(), NamedTextColor.GRAY)));
        if (hubSpawn() == null) return;
        savePlayLocation(p);
        Bukkit.getScheduler().runTask(plugin, () -> enterHub(p, true));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        e.quitMessage(Component.text("- ", NamedTextColor.RED).append(Component.text(p.getName(), NamedTextColor.GRAY)));
        savePlayLocation(p);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL) {
            if (inHub(e.getPlayer().getWorld())) e.setCancelled(true);
            return;
        }
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (isHubItem(e.getItem())) {
            e.setCancelled(true);
            enterPlay(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        World w = to.getWorld();
        if (!inHub(w)) return;
        if (to.getY() < w.getMinHeight() - 5) {
            Location s = hubSpawn();
            if (s != null) e.setTo(s);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onBreak(BlockBreakEvent e) {
        if (inHub(e.getBlock().getWorld()) && !isBuilder(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPlace(BlockPlaceEvent e) {
        if (inHub(e.getBlock().getWorld()) && !isBuilder(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player && inHub(e.getEntity().getWorld())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onFood(FoodLevelChangeEvent e) {
        if (inHub(e.getEntity().getWorld())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent e) {
        if (isHubItem(e.getItemDrop().getItemStack())
                || (inHub(e.getPlayer().getWorld()) && !isBuilder(e.getPlayer()))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && inHub(p.getWorld()) && !isBuilder(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSpawn(CreatureSpawnEvent e) {
        if (inHub(e.getLocation().getWorld()) && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onWeather(WeatherChangeEvent e) {
        if (inHub(e.getWorld()) && e.toWeatherState()) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- commands: /hub /play /heartfall

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String name = cmd.getName().toLowerCase();
        if (name.equals("heartfall")) return adminCommand(s, a);
        if (!(s instanceof Player p)) {
            s.sendMessage(Component.text("Players only.", NamedTextColor.RED));
            return true;
        }
        if (name.equals("hub")) enterHub(p, false);
        else enterPlay(p);
        return true;
    }

    private boolean adminCommand(CommandSender s, String[] a) {
        if (!s.hasPermission("heartfall.admin")) {
            s.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
            return true;
        }
        if (a.length == 0) {
            s.sendMessage(Component.text("Usage: /heartfall <createhub|sethub|reload>", NamedTextColor.RED));
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "reload" -> {
                plugin.reloadConfig();
                s.sendMessage(Component.text("Config reloaded.", NamedTextColor.GREEN));
            }
            case "sethub" -> {
                if (!(s instanceof Player p)) { s.sendMessage(Component.text("Players only.", NamedTextColor.RED)); return true; }
                if (!inHub(p.getWorld())) {
                    s.sendMessage(Component.text("Stand in the hub world (" + hubName() + ") to set its spawn.", NamedTextColor.RED));
                    return true;
                }
                saveHubSpawn(p.getLocation());
                s.sendMessage(Component.text("Hub spawn set to your position.", NamedTextColor.GREEN));
            }
            case "createhub" -> {
                if (!(s instanceof Player p)) { s.sendMessage(Component.text("Players only.", NamedTextColor.RED)); return true; }
                World w = Bukkit.getWorld(hubName());
                if (w == null) w = new WorldCreator(hubName()).generator(new HubBuilder.VoidGen()).createWorld();
                if (w == null) {
                    s.sendMessage(Component.text("Could not create the hub world.", NamedTextColor.RED));
                    return true;
                }
                Location spawn = HubBuilder.build(w);
                saveHubSpawn(spawn);
                w.setSpawnLocation(spawn);
                w.setDifficulty(Difficulty.PEACEFUL);
                s.sendMessage(Component.text("Hub built. Welcome to the lobby.", NamedTextColor.GREEN));
                enterHub(p, true);
            }
            default -> s.sendMessage(Component.text("Usage: /heartfall <createhub|sethub|reload>", NamedTextColor.RED));
        }
        return true;
    }
}
