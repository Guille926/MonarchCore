package com.monarchcore;

import com.monarchcore.commands.EconomyCommands;
import com.monarchcore.database.DatabaseManager;
import com.monarchcore.listeners.PlayerConnectionListener;
import com.monarchcore.managers.EconomyManager;
import com.monarchcore.utils.Utils;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.logging.Logger;

public class MonarchCore extends JavaPlugin {

    private static MonarchCore instance;
    private Logger logger;

    private DatabaseManager databaseManager;
    private EconomyManager economyManager;
    
    private FileConfiguration messagesConfig;

    @Override
    public void onEnable() {
        instance = this;
        logger = getLogger();

        // 1. CARGAR CONFIGURACIONES
        saveDefaultConfig(); // config.yml
        loadMessages();      // messages.yml

        // 2. BASE DE DATOS
        databaseManager = new DatabaseManager(this);

        // 3. ECONOMÍA (VAULT)
        if (!setupEconomy()) {
            logger.severe("Desactivado: Vault no encontrado.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // 4. REGISTRAR COMANDOS Y EVENTOS
        registerCommands();
        registerListeners();
        
        // 5. CARGAR DATOS DE JUGADORES ONLINE (EN CASO DE RELOAD)
        for (Player player : Bukkit.getOnlinePlayers()) {
            economyManager.loadPlayerToCache(player.getUniqueId());
        }

        logger.info("===================================");
        logger.info(" MonarchCore (1.21) Activado");
        logger.info(" Módulos: Economía");
        logger.info("===================================");
    }

    @Override
    public void onDisable() {
        // Guardar datos de jugadores conectados antes de desactivar
        if (economyManager != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                economyManager.unloadPlayerFromCache(player.getUniqueId());
            }
        }
        logger.info("MonarchCore desactivado.");
    }

    private void registerCommands() {
        // --- Economía ---
        EconomyCommands ecoCmd = new EconomyCommands(this);
        getCommand("pay").setExecutor(ecoCmd);
        getCommand("pay").setTabCompleter(ecoCmd);
        getCommand("money").setExecutor(ecoCmd);
        getCommand("money").setTabCompleter(ecoCmd);
    }
    
    private void registerListeners() {
        getServer().getPluginManager().registerEvents(new PlayerConnectionListener(this), this);
    }

    private void loadMessages() {
        File messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
        messagesConfig = YamlConfiguration.loadConfiguration(messagesFile);
        Utils.setMessages(messagesConfig);
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        economyManager = new EconomyManager(this);
        getServer().getServicesManager().register(Economy.class, economyManager, this, ServicePriority.Highest);
        return true;
    }

    public static MonarchCore getInstance() { return instance; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public EconomyManager getEconomyManager() { return economyManager; }
}