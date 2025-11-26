package com.monarchcore.listeners;

import com.monarchcore.MonarchCore;
import com.monarchcore.managers.EconomyManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class PlayerConnectionListener implements Listener {

    private final EconomyManager economyManager;

    public PlayerConnectionListener(MonarchCore plugin) {
        this.economyManager = plugin.getEconomyManager();
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Carga el balance del jugador en el caché de forma asíncrona
        economyManager.loadPlayerToCache(player.getUniqueId());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        // Guarda el balance del caché en la DB y lo elimina del caché de forma asíncrona
        economyManager.unloadPlayerFromCache(player.getUniqueId());
    }
}
