package com.monarchcore.commands;

import com.monarchcore.MonarchCore;
import com.monarchcore.managers.TeleportManager;
import com.monarchcore.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

// Importaciones necesarias
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

public class TeleportCommands implements CommandExecutor, TabCompleter {

    private final MonarchCore plugin;
    private final TeleportManager tm;

    public TeleportCommands(MonarchCore plugin) {
        this.plugin = plugin;
        this.tm = plugin.getTeleportManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) { Utils.msg(sender, "errors.player-only"); return true; }
        Player p = (Player) sender;
        String cmd = command.getName().toLowerCase();

        switch (cmd) {
            case "sethome": return handleSetHome(p, args);
            case "home": return handleHome(p, args);
            case "delhome": return handleDelHome(p, args);
            case "homes": return handleHomesList(p, args);
            case "spawn": return handleSpawn(p);
            case "setspawn": return handleSetSpawn(p);
            case "setfirstspawn": return handleSetFirstSpawn(p);
            case "tpa": return handleTpa(p, args);
            case "tpahere": return handleTpaHere(p, args);
            case "tpaccept": return handleTpAccept(p);
            case "tpdeny": return handleTpDeny(p);
        }
        return false;
    }

    // --- MANEJADORES ---

    private boolean handleSetHome(Player p, String[] args) {
        if (!p.hasPermission("monarch.sethome")) { Utils.msg(p, "errors.no-permission"); return true; }
        String name = (args.length > 0) ? args[0].toLowerCase() : plugin.getConfig().getString("homes.default-name", "hogar");
        String bedName = plugin.getConfig().getString("homes.bed-name", "cama");
        if (name.equalsIgnoreCase(bedName)) { Utils.msg(p, "homes.error-bed-reserved", "{bed_name}", bedName); return true; }
        if (!name.matches("[a-zA-Z0-9_]+")) { Utils.msg(p, "homes.error-invalid-name"); return true; }
        
        tm.getHomeCount(p).thenAccept(current -> {
            // La lógica de getMaxHomes ahora está aquí dentro para simplificar
            int max = p.isOp() || p.hasPermission("monarch.homes.unlimited") ? 1000 : 
                      p.getEffectivePermissions().stream()
                          .map(PermissionAttachmentInfo::getPermission)
                          .filter(perm -> perm.startsWith("monarch.homes."))
                          .map(perm -> perm.substring("monarch.homes.".length()))
                          .mapToInt(s -> { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; } })
                          .max().orElse(plugin.getConfig().getInt("homes.default-limit", 3));

            if (current >= max) {
                Utils.msg(p, "homes.error-limit-reached", "{limit}", String.valueOf(max));
                return;
            }

            double cost = plugin.getConfig().getDouble("costs.sethome", 0.0);
            if (cost > 0) {
                if (!plugin.getEconomyManager().has(p, cost)) {
                    Utils.msg(p, "homes.error-no-money", "{cost}", plugin.getEconomyManager().format(cost));
                    return;
                }
                plugin.getEconomyManager().withdrawPlayer(p, cost);
                Utils.msg(p, "&aCobrado &f" + plugin.getEconomyManager().format(cost));
            }
            tm.saveHome(p, name).thenRun(() -> Utils.msg(p, "homes.created", "{home_name}", name));
        });

        return true;
    }

    private boolean handleHome(Player p, String[] args) {
        if (!p.hasPermission("monarch.home")) { Utils.msg(p, "errors.no-permission"); return true; }
        
        if (args.length == 0) {
            tm.teleportHomeSmart(p, null);
            return true;
        }
        if (args.length == 1) {
            tm.teleportHomeSmart(p, args[0]);
            return true;
        }
        if (args.length == 2) {
            if (!p.hasPermission("monarch.homes.others")) {
                Utils.msg(p, "errors.no-permission");
                return true;
            }
            tm.teleportToOtherHome(p, args[0], args[1]);
            return true;
        }
        return true;
    }

    private boolean handleDelHome(Player p, String[] args) {
        if (!p.hasPermission("monarch.delhome")) { Utils.msg(p, "errors.no-permission"); return true; }
        if (args.length < 1) { Utils.msg(p, "homes.usage-delhome"); return true; }
        tm.deleteHome(p.getUniqueId(), args[0]).thenAccept(rows -> {
            if (rows > 0) Utils.msg(p, "homes.deleted", "{home_name}", args[0]);
            else Utils.msg(p, "homes.error-not-found", "{home_name}", args[0]);
        });
        return true;
    }

    private boolean handleHomesList(Player p, String[] args) {
        if (!p.hasPermission("monarch.homes")) { Utils.msg(p, "errors.no-permission"); return true; }
        if (args.length == 0) {
            tm.sendHomeList(p, p.getName());
            return true;
        }
        if (!p.hasPermission("monarch.homes.others")) { Utils.msg(p, "errors.no-permission"); return true; }
        tm.sendHomeList(p, args[0]);
        return true;
    }

    private boolean handleTpa(Player p, String[] args) {
        if (!p.hasPermission("monarch.tpa")) { Utils.msg(p, "errors.no-permission"); return true; }
        if (args.length < 1) { Utils.msg(p, "tpa.usage"); return true; }
        Player t = Bukkit.getPlayer(args[0]);
        if (t == null) { Utils.msg(p, "errors.player-not-found", "{target}", args[0]); return true; }
        tm.sendTpaRequest(p, t, false);
        return true;
    }
    private boolean handleTpaHere(Player p, String[] args) {
        if (!p.hasPermission("monarch.tpahere")) { Utils.msg(p, "errors.no-permission"); return true; }
        if (args.length < 1) { Utils.msg(p, "tpa.usage-here"); return true; }
        Player t = Bukkit.getPlayer(args[0]);
        if (t == null) { Utils.msg(p, "errors.player-not-found", "{target}", args[0]); return true; }
        tm.sendTpaRequest(p, t, true);
        return true;
    }
    private boolean handleTpAccept(Player p) { if(!p.hasPermission("monarch.tpaccept")){Utils.msg(p,"errors.no-permission");return true;} tm.acceptRequest(p); return true; }
    private boolean handleTpDeny(Player p) { if(!p.hasPermission("monarch.tpdeny")){Utils.msg(p,"errors.no-permission");return true;} tm.denyRequest(p); return true; }

    private boolean handleSpawn(Player p) { if(!p.hasPermission("monarch.spawn")){Utils.msg(p,"errors.no-permission");return true;} tm.teleportToSpawn(p); return true; }
    private boolean handleSetSpawn(Player p) { if(!p.hasPermission("monarch.setspawn")){Utils.msg(p,"errors.no-permission");return true;} tm.setSpawn(p,"default"); return true; }
    private boolean handleSetFirstSpawn(Player p) { if(!p.hasPermission("monarch.setspawn")){Utils.msg(p,"errors.no-permission");return true;} tm.setSpawn(p,"first"); return true; }


    // ==========================================
    // AUTOCOMPLETADO CORREGIDO
    // ==========================================
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player)) return Collections.emptyList();
        Player p = (Player) sender;
        String cmd = command.getName().toLowerCase();

        // 1. /home
        if (cmd.equals("home")) {
            if (args.length == 1) {
                // Intentar primero con jugador en línea
                Player onlineTarget = Bukkit.getPlayer(args[0]);
                UUID targetUuid;
                if (onlineTarget != null) {
                    targetUuid = onlineTarget.getUniqueId();
                } else {
                    // Si no está en línea, usar el método obsoleto con advertencia suprimida
                    targetUuid = Bukkit.getOfflinePlayer(args[0]).getUniqueId();
                }
                List<String> homes = tm.getHomeNamesFromDB(targetUuid).join();
                if (plugin.getConfig().getBoolean("homes.show-bed-in-list")) homes.add(plugin.getConfig().getString("homes.bed-name", "cama"));
                
                if (p.hasPermission("monarch.homes.others")) {
                    homes.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));
                }
                return filter(homes, args[0]);
            }
            // Admin: /home jugador [TAB] -> Sus casas
            if (args.length == 2 && p.hasPermission("monarch.homes.others")) {
                // Buscar jugador primero en línea
                Player onlineTarget = Bukkit.getPlayer(args[0]);
                if (onlineTarget != null) {
                    return filter(tm.getHomeNamesFromDB(onlineTarget.getUniqueId()).join(), args[1]);
                }
                
                // Si no está en línea, buscar en la base de datos
                UUID targetUuid = Bukkit.getOfflinePlayer(args[0]).getUniqueId();
                List<String> homes = tm.getHomeNamesFromDB(targetUuid).join();
                if (!homes.isEmpty()) {
                    return filter(homes, args[1]);
                }
            }
        }

        // 2. /delhome (SIN Cama, SIN Jugadores)
        if (cmd.equals("delhome") && args.length == 1) {
            return filter(tm.getHomeNamesFromDB(p.getUniqueId()).join(), args[0]);
        }

        // 3. /homes (Solo jugadores si es admin)
        if (cmd.equals("homes") && args.length == 1) {
            if (p.hasPermission("monarch.homes.others")) {
                return null; // Jugadores online
            } else {
                return Collections.emptyList(); // Nada para usuarios normales
            }
        }

        // 4. /tpa y /tpahere (Sugiere Jugadores explícitamente)
        if ((cmd.equals("tpa") || cmd.equals("tpahere")) && args.length == 1) {
            // Devolver lista de jugadores online (menos uno mismo)
            return Bukkit.getOnlinePlayers().stream()
                    .filter(player -> !player.getUniqueId().equals(p.getUniqueId()))
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase().startsWith(args[0].toLowerCase()))
                    .collect(Collectors.toList());
        }

        // 5. /tpaccept y /tpdeny (Nada)
        if (cmd.equals("tpaccept") || cmd.equals("tpdeny")) {
            return Collections.emptyList();
        }

        return Collections.emptyList();
    }
    
    private List<String> filter(List<String> list, String input) {
        String f = input.toLowerCase();
        return list.stream().filter(s -> s.toLowerCase().startsWith(f)).collect(Collectors.toList());
    }
}