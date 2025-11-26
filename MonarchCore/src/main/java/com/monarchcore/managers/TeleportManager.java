package com.monarchcore.managers;

import com.monarchcore.MonarchCore;
import com.monarchcore.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent; // [NUEVO] Importante
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class TeleportManager implements Listener {

    private final MonarchCore plugin;
    private final String dbUrl;

    // Control de Warmup
    private final HashMap<UUID, Integer> pendingTeleports = new HashMap<>();
    private final HashMap<UUID, Location> startLocations = new HashMap<>();
    private final HashMap<UUID, Location> lastLocations = new HashMap<>();

    // TPA
    private final HashMap<UUID, UUID> tpaRequests = new HashMap<>();
    private final HashMap<UUID, UUID> tpaHereRequests = new HashMap<>();
    private final HashMap<UUID, Integer> requestTasks = new HashMap<>();

    public TeleportManager(MonarchCore plugin) {
        this.plugin = plugin;
        this.dbUrl = "jdbc:sqlite:" + new File(plugin.getDataFolder(), "database.db").getAbsolutePath();
    }

    public void init() {
        createHomesTable();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    // ==========================================
    // NUEVO: SISTEMA DE RESPAWN (Muerte)
    // ==========================================
    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        // 1. Si tiene cama válida (Vanilla), respetarla.
        if (event.isBedSpawn()) {
            return; // Dejamos que Minecraft haga su trabajo
        }
        
        // 2. Si no tiene cama, buscar el Spawn del Plugin
        Location spawnLoc = getSpawnLocation("default");
        if (spawnLoc != null) {
            event.setRespawnLocation(spawnLoc);
        }
        // Si no hay spawn del plugin, usará el spawn del mundo por defecto.
    }

    // ==========================================
    // 1. SISTEMA CENTRAL DE TELETRANSPORTE
    // ==========================================
    public void teleport(Player player, Location destination, String destinationName, double cost) {
        if (destination == null) {
            Utils.msg(player, "&cError: Destino inválido o mundo no cargado.");
            return;
        }

        if (pendingTeleports.containsKey(player.getUniqueId())) {
            Utils.msg(player, "tpa.error-other-pending");
            return;
        }

        FileConfiguration config = plugin.getConfig();
        int seconds = config.getInt("teleport.warmup", 3);
        boolean bypass = player.hasPermission("monarch.warmup.bypass");

        if (seconds <= 0 || bypass) {
            executeTeleport(player, destination, cost, destinationName);
            return;
        }

        Utils.msg(player, "teleport-init", "{seconds}", String.valueOf(seconds), "{home_name}", destinationName);
        startLocations.put(player.getUniqueId(), player.getLocation());

        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            pendingTeleports.remove(player.getUniqueId());
            startLocations.remove(player.getUniqueId());
            executeTeleport(player, destination, cost, destinationName);
        }, seconds * 20L);

        pendingTeleports.put(player.getUniqueId(), task.getTaskId());
    }

    private void executeTeleport(Player player, Location location, double cost, String name) {
        if (cost > 0 && plugin.getEconomyManager() != null) {
            if (!plugin.getEconomyManager().has(player, cost)) {
                Utils.msg(player, "homes.error-no-money", "{cost}", plugin.getEconomyManager().format(cost));
                return;
            }
            plugin.getEconomyManager().withdrawPlayer(player, cost);
            Utils.msg(player, "&aSe han cobrado &f" + plugin.getEconomyManager().format(cost) + "&a por el viaje.");
        }

        if (plugin.getConfig().getBoolean("back.save-on-teleport")) {
            lastLocations.put(player.getUniqueId(), player.getLocation());
        }

        player.teleport(location);
        player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        Utils.msg(player, "homes.teleport-success", "{home_name}", name);
    }

    public void cancelTeleport(Player player, String reasonKey) {
        if (pendingTeleports.containsKey(player.getUniqueId())) {
            Bukkit.getScheduler().cancelTask(pendingTeleports.remove(player.getUniqueId()));
            startLocations.remove(player.getUniqueId());
            if (reasonKey != null) Utils.msg(player, reasonKey);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!pendingTeleports.containsKey(player.getUniqueId())) return;
        if (!plugin.getConfig().getBoolean("teleport.cancel-on-move")) return;

        boolean strict = plugin.getConfig().getBoolean("teleport.strict-movement");
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        boolean moved = strict ? 
            (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) :
            (from.getBlockX() != to.getBlockX() || from.getBlockY() != to.getBlockY() || from.getBlockZ() != to.getBlockZ());

        if (moved) cancelTeleport(player, "homes.teleport-moved");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancelTeleport(event.getPlayer(), null);
    }

    // ==========================================
    // 2. GESTIÓN DE HOMES (SQLITE)
    // ==========================================

    public CompletableFuture<Void> saveHome(Player player, String homeName) {
        Location loc = player.getLocation();
        return CompletableFuture.runAsync(() -> {
            String sql = "REPLACE INTO homes (uuid, name, world, x, y, z, yaw, pitch) VALUES(?, ?, ?, ?, ?, ?, ?, ?)";
            try (Connection conn = DriverManager.getConnection(dbUrl);
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, player.getUniqueId().toString());
                pstmt.setString(2, homeName.toLowerCase());
                pstmt.setString(3, loc.getWorld().getName());
                pstmt.setDouble(4, loc.getX());
                pstmt.setDouble(5, loc.getY());
                pstmt.setDouble(6, loc.getZ());
                pstmt.setFloat(7, loc.getYaw());
                pstmt.setFloat(8, loc.getPitch());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public CompletableFuture<Integer> deleteHome(UUID uuid, String homeName) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "DELETE FROM homes WHERE uuid = ? AND name = ?";
            try (Connection conn = DriverManager.getConnection(dbUrl);
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                pstmt.setString(2, homeName.toLowerCase());
                return pstmt.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
                return 0;
            }
        });
    }

    public void teleportHomeSmart(Player player, String argName) {
        runAsync(() -> {
            List<String> foundHomes = getHomeNamesFromDB(player.getUniqueId()).join();
            String bedName = plugin.getConfig().getString("homes.bed-name", "cama");
            // Usar getBedSpawnLocation con parámetro de mundo para mejor compatibilidad
            boolean hasBed = player.getRespawnLocation() != null;
            
            if (argName != null) {
                if (argName.equalsIgnoreCase(bedName) && hasBed) {
                    runSync(() -> teleportToBed(player));
                } else if (foundHomes.contains(argName.toLowerCase())) {
                    teleportToSpecificHome(player, player.getUniqueId(), argName.toLowerCase());
                } else {
                    runSync(() -> Utils.msg(player, "homes.error-not-found", "{home_name}", argName));
                }
                return;
            }

            int total = foundHomes.size() + (hasBed ? 1 : 0);
            if (total == 0) {
                runSync(() -> Utils.msg(player, "homes.list-empty"));
            } else if (total == 1) {
                if (hasBed && foundHomes.isEmpty()) runSync(() -> teleportToBed(player));
                else teleportToSpecificHome(player, player.getUniqueId(), foundHomes.get(0));
            } else {
                runSync(() -> {
                    Utils.msg(player, "homes.usage-home");
                    sendHomeList(player, player.getName());
                });
            }
        });
    }

    public void teleportToOtherHome(Player admin, String targetName, String homeName) {
        runAsync(() -> {
            // Primero intentar con jugador en línea
            Player onlineTarget = Bukkit.getPlayer(targetName);
            if (onlineTarget != null) {
                if (!hasHomes(onlineTarget.getUniqueId())) {
                    runSync(() -> Utils.msg(admin, "homes.admin-list-empty", "{player}", targetName));
                    return;
                }
                teleportToSpecificHome(admin, onlineTarget.getUniqueId(), homeName.toLowerCase());
                return;
            }
            
            // Si no está en línea, usar el método obsoleto
            OfflinePlayer offlineTarget = Bukkit.getOfflinePlayer(targetName);
            if (!hasHomes(offlineTarget.getUniqueId())) {
                runSync(() -> Utils.msg(admin, "homes.admin-list-empty", "{player}", targetName));
                return;
            }
            teleportToSpecificHome(admin, offlineTarget.getUniqueId(), homeName.toLowerCase());
        });
    }
    
    private void teleportToSpecificHome(Player viewer, UUID ownerUUID, String homeName) {
        String sql = "SELECT * FROM homes WHERE uuid = ? AND name = ?";
        try (Connection conn = DriverManager.getConnection(dbUrl);
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, ownerUUID.toString());
            pstmt.setString(2, homeName);
            ResultSet rs = pstmt.executeQuery();
            
            if (rs.next()) {
                String wName = rs.getString("world");
                double x = rs.getDouble("x"), y = rs.getDouble("y"), z = rs.getDouble("z");
                float yaw = rs.getFloat("yaw"), pitch = rs.getFloat("pitch");
                
                runSync(() -> {
                    World w = Bukkit.getWorld(wName);
                    if (w == null) {
                        Utils.msg(viewer, "&cEl mundo de ese hogar no está cargado.");
                        return;
                    }
                    Location loc = new Location(w, x, y, z, yaw, pitch);
                    double cost = viewer.getUniqueId().equals(ownerUUID) ? plugin.getConfig().getDouble("costs.home", 0.0) : 0.0;
                    teleport(viewer, loc, homeName, cost);
                });
            } else {
                runSync(() -> Utils.msg(viewer, "homes.error-not-found", "{home_name}", homeName));
            }
        } catch (SQLException e) { e.printStackTrace(); }
    }

    public void sendHomeList(Player viewer, String targetName) {
        runAsync(() -> {
            OfflinePlayer target = Bukkit.getOfflinePlayer(UUID.fromString(targetName));
            UUID targetId = target.getUniqueId();
            boolean isSelf = viewer.getUniqueId().equals(targetId);
            
            List<String> homes = getHomeNamesFromDB(targetId).join();
            boolean hasBed = target.isOnline() && target.getPlayer().getRespawnLocation() != null;
            
            if (homes.isEmpty() && !hasBed) {
                runSync(() -> {
                    if (isSelf) Utils.msg(viewer, "homes.list-empty");
                    else Utils.msg(viewer, "homes.admin-list-empty", "{player}", targetName);
                });
                return;
            }

            StringBuilder sb = new StringBuilder();
            int count = 0;
            String bedName = plugin.getConfig().getString("homes.bed-name", "cama");

            if (hasBed && plugin.getConfig().getBoolean("homes.show-bed-in-list")) {
                sb.append("&e").append(bedName).append("&7, ");
                count++;
            }
            for (String h : homes) {
                sb.append("&a").append(h).append("&7, ");
                count++;
            }

            String finalMsg = sb.length() > 2 ? sb.substring(0, sb.length() - 2) : "";
            String sCount = String.valueOf(count);

            runSync(() -> {
                if (isSelf) Utils.msg(viewer, "homes.list-header", "{count}", sCount);
                else Utils.msg(viewer, "homes.admin-list-header", "{player}", targetName, "{count}", sCount);
                Utils.msgNoPrefix(viewer, finalMsg);
            });
        });
    }

    public CompletableFuture<List<String>> getHomeNamesFromDB(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            List<String> list = new ArrayList<>();
            String sql = "SELECT name FROM homes WHERE uuid = ?";
            try (Connection conn = DriverManager.getConnection(dbUrl);
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                ResultSet rs = pstmt.executeQuery();
                while (rs.next()) list.add(rs.getString("name"));
            } catch (SQLException e) {
                e.printStackTrace();
            }
            return list;
        });
    }
    
    public boolean hasHomes(UUID uuid) {
        return !getHomeNamesFromDB(uuid).join().isEmpty();
    }

    private void teleportToBed(Player player) {
        Location respawnLoc = player.getRespawnLocation();
        String bedName = plugin.getConfig().getString("homes.bed-name", "cama");
        if (respawnLoc != null) {
            double cost = plugin.getConfig().getDouble("costs.home", 0.0);
            teleport(player, respawnLoc, bedName, cost);
        } else {
            Utils.msg(player, "homes.error-no-bed");
        }
    }

    // ==========================================
    // 3. SPAWN (Config)
    // ==========================================
    public void setSpawn(Player player, String type) {
        Location loc = player.getLocation();
        String path = "locations.spawn." + type;
        FileConfiguration config = plugin.getConfig();
        config.set(path + ".world", loc.getWorld().getName());
        config.set(path + ".x", loc.getX());
        config.set(path + ".y", loc.getY());
        config.set(path + ".z", loc.getZ());
        config.set(path + ".yaw", loc.getYaw());
        config.set(path + ".pitch", loc.getPitch());
        plugin.saveConfig();
        if (type.equals("first")) Utils.msg(player, "spawn.set-first-spawn-success");
        else Utils.msg(player, "spawn.set-success");
    }

    public void teleportToSpawn(Player player) {
        Location loc = getSpawnLocation("default");
        if (loc == null) {
            Utils.msg(player, "spawn.error-no-spawn");
            return;
        }
        teleport(player, loc, "Spawn", plugin.getConfig().getDouble("costs.spawn", 0.0));
    }

    // Auxiliar para obtener spawn (Reutilizado en Respawn Event)
    private Location getSpawnLocation(String type) {
        FileConfiguration config = plugin.getConfig();
        String path = "locations.spawn." + type;
        if (!config.contains(path + ".world")) return null;
        
        World world = Bukkit.getWorld(config.getString(path + ".world"));
        if (world == null) return null;
        
        return new Location(world, 
            config.getDouble(path + ".x"), config.getDouble(path + ".y"), config.getDouble(path + ".z"),
            (float)config.getDouble(path + ".yaw"), (float)config.getDouble(path + ".pitch"));
    }

    // ==========================================
    // 4. TPA
    // ==========================================
    public void sendTpaRequest(Player sender, Player target, boolean isHere) {
        if (sender.equals(target)) { Utils.msg(sender, "tpa.error-cannot-send-self"); return; }
        cleanRequest(target.getUniqueId());
        UUID sId = sender.getUniqueId(), tId = target.getUniqueId();
        
        if (isHere) {
            tpaHereRequests.put(tId, sId);
            Utils.msg(sender, "tpa.request-sent-tpahere", "{target}", target.getName());
        } else {
            tpaRequests.put(tId, sId);
            Utils.msg(sender, "tpa.request-sent-tpa", "{target}", target.getName());
        }
        sendClickableRequest(sender, target, isHere);
        
        int taskId = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (tpaRequests.containsKey(tId) || tpaHereRequests.containsKey(tId)) {
                cleanRequest(tId);
                Utils.msg(sender, "tpa.request-expired-sender", "{target}", target.getName());
                Utils.msg(target, "tpa.request-expired-target", "{sender}", sender.getName());
            }
        }, plugin.getConfig().getInt("tpa.request-expiry", 60) * 20L).getTaskId();
        requestTasks.put(tId, taskId);
    }

    public void acceptRequest(Player target) {
        UUID tId = target.getUniqueId();
        if (tpaRequests.containsKey(tId)) {
            UUID sId = tpaRequests.remove(tId);
            cleanRequest(tId);
            Player sender = Bukkit.getPlayer(sId);
            if (sender == null) { Utils.msg(target, "tpa.error-target-offline"); return; }
            Utils.msg(target, "tpa.request-accepted-target", "{sender}", sender.getName());
            Utils.msg(sender, "tpa.request-accepted-sender", "{target}", target.getName());
            teleport(sender, target.getLocation(), target.getName(), plugin.getConfig().getDouble("costs.tpa", 0.0));
        } else if (tpaHereRequests.containsKey(tId)) {
            UUID sId = tpaHereRequests.remove(tId);
            cleanRequest(tId);
            Player sender = Bukkit.getPlayer(sId);
            if (sender == null) { Utils.msg(target, "tpa.error-target-offline"); return; }
            Utils.msg(target, "tpa.request-accepted-target", "{sender}", sender.getName());
            Utils.msg(sender, "tpa.request-accepted-sender", "{target}", target.getName());
            teleport(target, sender.getLocation(), sender.getName(), 0.0);
        } else {
            Utils.msg(target, "tpa.error-no-request");
        }
    }

    public void denyRequest(Player target) {
        UUID tId = target.getUniqueId();
        if (tpaRequests.containsKey(tId) || tpaHereRequests.containsKey(tId)) {
            UUID sId = tpaRequests.containsKey(tId) ? tpaRequests.get(tId) : tpaHereRequests.get(tId);
            cleanRequest(tId);
            Utils.msg(target, "tpa.request-denied-target");
            Player sender = Bukkit.getPlayer(sId);
            if (sender != null) Utils.msg(sender, "tpa.request-denied-sender", "{target}", target.getName());
        } else {
            Utils.msg(target, "tpa.error-no-request");
        }
    }

    private void cleanRequest(UUID tId) {
        tpaRequests.remove(tId); tpaHereRequests.remove(tId);
        if (requestTasks.containsKey(tId)) Bukkit.getScheduler().cancelTask(requestTasks.remove(tId));
    }

    private void sendClickableRequest(Player sender, Player target, boolean isHere) {
        String msg = isHere ? "tpa.request-received-tpahere" : "tpa.request-received-tpa";
        Utils.msg(target, msg, "{sender}", sender.getName());

        Component accept = Component.text("[ACEPTAR] ")
                .color(NamedTextColor.GREEN)
                .decorate(TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/tpaccept"))
                .hoverEvent(HoverEvent.showText(Component.text("Aceptar solicitud").color(NamedTextColor.GREEN)));

        Component deny = Component.text(" [DENEGAR]")
                .color(NamedTextColor.RED)
                .decorate(TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/tpdeny"))
                .hoverEvent(HoverEvent.showText(Component.text("Rechazar solicitud").color(NamedTextColor.RED)));

        target.sendMessage(accept.append(deny));
    }

    private void createHomesTable() {
        try (Connection conn = DriverManager.getConnection(dbUrl); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS homes (uuid VARCHAR(36), name VARCHAR(32), world VARCHAR(64), x DOUBLE, y DOUBLE, z DOUBLE, yaw FLOAT, pitch FLOAT, PRIMARY KEY (uuid, name));");
        } catch (SQLException e) { e.printStackTrace(); }
    }
    private void runAsync(Runnable r) { Bukkit.getScheduler().runTaskAsynchronously(plugin, r); }
    private void runSync(Runnable r) { Bukkit.getScheduler().runTask(plugin, r); }
    public CompletableFuture<Integer> getHomeCount(Player p) {
        return getHomeNamesFromDB(p.getUniqueId()).thenApply(List::size);
    }
}