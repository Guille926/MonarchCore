package com.monarchcore.database;

import com.monarchcore.MonarchCore;
import com.monarchcore.utils.Utils;

import java.io.File;
import java.sql.*;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class DatabaseManager {

    private final MonarchCore plugin;
    private final String url;

    public DatabaseManager(MonarchCore plugin) {
        this.plugin = plugin;
        this.url = "jdbc:sqlite:" + new File(plugin.getDataFolder(), "database.db").getAbsolutePath();
        initDatabase();
    }

    private void initDatabase() {
        try {
            if (!plugin.getDataFolder().exists()) {
                plugin.getDataFolder().mkdirs();
            }
            createTable();
            Utils.log("&aBase de datos SQLite inicializada correctamente.");
        } catch (Exception e) {
            Utils.log("&4Error crítico al inicializar la base de datos:");
            e.printStackTrace();
        }
    }
    
    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url);
    }

    private void createTable() {
        String sql = "CREATE TABLE IF NOT EXISTS economy (" +
                     "uuid VARCHAR(36) PRIMARY KEY, " +
                     "player_name VARCHAR(16), " +
                     "balance DOUBLE DEFAULT 0.0" +
                     ");";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        } catch (SQLException e) {
            Utils.log("&4Error al crear la tabla de economía.");
            e.printStackTrace();
        }
    }

    // ==========================================
    // MÉTODOS DE ECONOMÍA (ASÍNCRONOS)
    // ==========================================

    public CompletableFuture<Void> createPlayerAccount(UUID uuid, String name, double defaultBalance) {
        return CompletableFuture.runAsync(() -> {
            if (hasAccount(uuid).join()) return;

            String sql = "INSERT INTO economy(uuid, player_name, balance) VALUES(?, ?, ?)";
            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                pstmt.setString(2, name);
                pstmt.setDouble(3, defaultBalance);
                pstmt.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public CompletableFuture<Boolean> hasAccount(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT uuid FROM economy WHERE uuid = ?";
            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                ResultSet rs = pstmt.executeQuery();
                return rs.next();
            } catch (SQLException e) {
                e.printStackTrace();
                return false;
            }
        });
    }

    public CompletableFuture<Double> getBalance(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT balance FROM economy WHERE uuid = ?";
            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                ResultSet rs = pstmt.executeQuery();
                if (rs.next()) {
                    return rs.getDouble("balance");
                }
            } catch (SQLException e) {
                e.printStackTrace();
            }
            return 0.0;
        });
    }

    public CompletableFuture<Void> setBalance(UUID uuid, double amount) {
        return CompletableFuture.runAsync(() -> {
            String sql = "UPDATE economy SET balance = ? WHERE uuid = ?";
            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setDouble(1, amount);
                pstmt.setString(2, uuid.toString());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public void updateName(UUID uuid, String newName) {
        CompletableFuture.runAsync(() -> {
            String sql = "UPDATE economy SET player_name = ? WHERE uuid = ?";
            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, newName);
                pstmt.setString(2, uuid.toString());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }
}