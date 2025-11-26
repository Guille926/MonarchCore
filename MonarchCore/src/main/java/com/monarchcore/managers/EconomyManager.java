package com.monarchcore.managers;

import com.monarchcore.MonarchCore;
import com.monarchcore.database.DatabaseManager;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

public class EconomyManager implements Economy {

    private final MonarchCore plugin;
    private final DatabaseManager db;
    private final Map<UUID, Double> balanceCache = new ConcurrentHashMap<>();

    public EconomyManager(MonarchCore plugin) {
        this.plugin = plugin;
        this.db = plugin.getDatabaseManager();
    }
    
    // ==========================================
    // MÉTODOS DE CACHÉ
    // ==========================================

    public void loadPlayerToCache(UUID uuid) {
        if (balanceCache.containsKey(uuid)) return;
        
        db.getBalance(uuid).thenAccept(balance -> {
            balanceCache.put(uuid, balance);
        });
    }

    public void unloadPlayerFromCache(UUID uuid) {
        if (!balanceCache.containsKey(uuid)) return;
        
        // Guardar en la DB y luego eliminar del caché
        db.setBalance(uuid, balanceCache.get(uuid)).thenRun(() -> {
            balanceCache.remove(uuid);
        });
    }


    // ==========================================
    // CONFIGURACIÓN BÁSICA
    // ==========================================

    @Override
    public boolean isEnabled() {
        return plugin.isEnabled();
    }

    @Override
    public String getName() {
        return "MonarchCore";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return 0;
    }

    @Override
    public String format(double amount) {
        NumberFormat formatter = NumberFormat.getInstance(Locale.forLanguageTag("es-ES"));
        formatter.setMaximumFractionDigits(0);
        formatter.setMinimumFractionDigits(0);
        return formatter.format(amount);
    }

    @Override
    public String currencyNamePlural() {
        return "Monedas";
    }

    @Override
    public String currencyNameSingular() {
        return "Moneda";
    }

    // ==========================================
    // MÉTODOS DE SALDO (BALANCE) - LÓGICA REAL
    // ==========================================

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return db.hasAccount(player.getUniqueId()).join();
    }

    @Override
    public double getBalance(OfflinePlayer player) {
        // Si el jugador está online, usar caché. Si no, ir a la DB.
        if (player.isOnline()) {
            return balanceCache.getOrDefault(player.getUniqueId(), 0.0);
        }
        
        if (!hasAccount(player)) {
            createPlayerAccount(player);
            return 1000.0; // Devuelve el balance inicial sin esperar a la DB
        }
        return db.getBalance(player.getUniqueId()).join();
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return getBalance(player) >= amount;
    }

    // ==========================================
    // TRANSACCIONES - LÓGICA REAL
    // ==========================================

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        if (amount < 0) {
            return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "No puedes retirar cantidades negativas.");
        }

        // Solo permitir transacciones a jugadores online para seguridad del caché
        if (!player.isOnline()) {
            return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "El jugador debe estar conectado.");
        }

        double balance = getBalance(player);

        if (balance < amount) {
            return new EconomyResponse(0, balance, EconomyResponse.ResponseType.FAILURE, "Fondos insuficientes.");
        }

        double newBalance = balance - amount;
        balanceCache.put(player.getUniqueId(), newBalance);

        return new EconomyResponse(amount, newBalance, EconomyResponse.ResponseType.SUCCESS, "");
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        if (amount < 0) {
            return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "No puedes depositar cantidades negativas.");
        }
        
        // Solo permitir transacciones a jugadores online para seguridad del caché
        if (!player.isOnline()) {
            return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "El jugador debe estar conectado.");
        }

        double balance = getBalance(player);
        double newBalance = balance + amount;
        balanceCache.put(player.getUniqueId(), newBalance);

        return new EconomyResponse(amount, newBalance, EconomyResponse.ResponseType.SUCCESS, "");
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        if (hasAccount(player)) return false;
        
        double initialBalance = 1000.0;
        db.createPlayerAccount(player.getUniqueId(), player.getName(), initialBalance).join();
        
        if (player.isOnline()) {
            balanceCache.put(player.getUniqueId(), initialBalance);
        }
        
        return true;
    }

    // ==========================================
    // COMPATIBILIDAD CON STRINGS (DEPRECATED)
    // Redirigen a los métodos de arriba
    // ==========================================

    @Override
    public boolean hasAccount(String playerName) {
        return hasAccount(Bukkit.getOfflinePlayer(playerName));
    }
    
    @Override
    public double getBalance(String playerName) {
        return getBalance(Bukkit.getOfflinePlayer(playerName));
    }
    
    @Override
    public boolean has(String playerName, double amount) {
        return has(Bukkit.getOfflinePlayer(playerName), amount);
    }
    
    @Override
    public EconomyResponse withdrawPlayer(String playerName, double amount) {
        return withdrawPlayer(Bukkit.getOfflinePlayer(playerName), amount);
    }
    
    @Override
    public EconomyResponse depositPlayer(String playerName, double amount) {
        return depositPlayer(Bukkit.getOfflinePlayer(playerName), amount);
    }
    
    @Override
    public boolean createPlayerAccount(String playerName) {
        return createPlayerAccount(Bukkit.getOfflinePlayer(playerName));
    }

    // ==========================================
    // MÉTODOS POR MUNDO (NECESARIOS PARA EVITAR ERRORES)
    // Ignoramos el mundo y redirigimos a la lógica global
    // ==========================================

    @Override public boolean createPlayerAccount(String playerName, String worldName) { return createPlayerAccount(playerName); }
    @Override public boolean hasAccount(String playerName, String worldName) { return hasAccount(playerName); }
    @Override public double getBalance(String playerName, String world) { return getBalance(playerName); }
    @Override public boolean has(String playerName, String worldName, double amount) { return has(playerName, amount); }
    @Override public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) { return withdrawPlayer(playerName, amount); }
    @Override public EconomyResponse depositPlayer(String playerName, String worldName, double amount) { return depositPlayer(playerName, amount); }
    
    @Override public boolean hasAccount(OfflinePlayer player, String worldName) { return hasAccount(player); }
    @Override public double getBalance(OfflinePlayer player, String world) { return getBalance(player); }
    @Override public boolean has(OfflinePlayer player, String worldName, double amount) { return has(player, amount); }
    @Override public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) { return withdrawPlayer(player, amount); }
    @Override public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) { return depositPlayer(player, amount); }
    @Override public boolean createPlayerAccount(OfflinePlayer player, String worldName) { return createPlayerAccount(player); }

    // ==========================================
    // MÉTODOS DE BANCO (NO IMPLEMENTADOS)
    // ==========================================
    @Override public EconomyResponse createBank(String name, String player) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse createBank(String name, OfflinePlayer player) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse deleteBank(String name) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse bankBalance(String name) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse bankHas(String name, double amount) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse bankWithdraw(String name, double amount) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse bankDeposit(String name, double amount) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse isBankOwner(String name, String playerName) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse isBankOwner(String name, OfflinePlayer player) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse isBankMember(String name, String playerName) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public EconomyResponse isBankMember(String name, OfflinePlayer player) { return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Bancos no soportados"); }
    @Override public List<String> getBanks() { return null; }
}