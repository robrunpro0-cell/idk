package com.smp.core;

import org.bukkit.plugin.java.JavaPlugin;

public final class SmpPlugin extends JavaPlugin {

    private RankManager ranks;
    private NpcManager npcs;
    private HomeManager homes;
    private LobbyManager lobby;
    private HudManager hud;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getDataFolder().mkdirs();
        ranks = new RankManager(this);
        npcs = new NpcManager(this);
        homes = new HomeManager(this);
        lobby = new LobbyManager(this, npcs);
        hud = new HudManager(this, ranks);
        getLogger().info("SmpCore enabled.");
    }

    @Override
    public void onDisable() {
        if (ranks != null) ranks.save();
        if (npcs != null) npcs.save();
        if (homes != null) homes.save();
    }
}
