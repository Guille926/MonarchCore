package com.monarchcore.commands;

import com.monarchcore.MonarchCore;
import com.monarchcore.managers.EconomyManager;
import com.monarchcore.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class EconomyCommands implements CommandExecutor, TabCompleter {

    private final MonarchCore plugin;
    private final EconomyManager eco;

    public EconomyCommands(MonarchCore plugin) {
        this.plugin = plugin;
        this.eco = plugin.getEconomyManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("pay")) {
            return handlePay(sender, args);
        }
        if (command.getName().equalsIgnoreCase("money") || command.getName().equalsIgnoreCase("balance")) {
            return handleMoney(sender, args);
        }
        return false;
    }

    // ==========================================
    // LÓGICA: /PAY
    // ==========================================
    private boolean handlePay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            Utils.msg(sender, "errors.player-only");
            return true;
        }

        if (!sender.hasPermission("monarch.pay")) {
            Utils.msg(sender, "errors.no-permission");
            return true;
        }

        Player p = (Player) sender;

        if (args.length < 2) {
            Utils.msg(p, "pay.usage"); // Mantenemos este porque /pay a secas no hace nada
            return true;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null) {
            Utils.msg(p, "errors.player-not-found", "{target}", args[0]);
            return true;
        }

        if (target.equals(p)) {
            Utils.msg(p, "errors.cannot-pay-self");
            return true;
        }

        double amount;
        try {
            amount = Double.parseDouble(args[1]);
        } catch (NumberFormatException e) {
            Utils.msg(p, "errors.invalid-amount", "{amount}", args[1]);
            return true;
        }

        if (amount <= 0) {
            Utils.msg(p, "errors.negative-amount");
            return true;
        }

        if (!eco.has(p, amount)) {
            Utils.msg(p, "pay.not-enough-money", "{amount}", eco.format(amount));
            return true;
        }

        eco.withdrawPlayer(p, amount);
        eco.depositPlayer(target, amount);

        // Usamos eco.format para que salga "10" o "1.000" y no "10.0"
        Utils.msg(p, "pay.success-sender", 
                  "{amount}", eco.format(amount), 
                  "{receiver}", target.getName());
                  
        Utils.msg(target, "pay.success-receiver", 
                  "{amount}", eco.format(amount), 
                  "{sender}", p.getName());

        return true;
    }

    // ==========================================
    // LÓGICA: /MONEY
    // ==========================================
    private boolean handleMoney(CommandSender sender, String[] args) {
        
        // 1. /money (Sin argumentos -> Ver saldo propio)
        if (args.length == 0) {
            if (!(sender instanceof Player)) {
                Utils.msg(sender, "errors.player-only"); // Consola necesita args
                return true;
            }
            if (!sender.hasPermission("monarch.money")) {
                Utils.msg(sender, "errors.no-permission");
                return true;
            }
            double balance = eco.getBalance((Player) sender);
            Utils.msg(sender, "money.balance-self", "{balance}", eco.format(balance));
            return true;
        }

        String arg0 = args[0].toLowerCase();

        // 2. Comandos Admin (give, set, take)
        if (arg0.equals("give") || arg0.equals("set") || arg0.equals("take")) {
            return handleAdminMoney(sender, args);
        }

        // 3. Ver saldo de otro (/money Jugador)
        if (!sender.hasPermission("monarch.money.others")) {
            Utils.msg(sender, "errors.no-permission");
            return true;
        }

        // Obtener el jugador, primero intentamos si está en línea
        OfflinePlayer target = Bukkit.getPlayer(args[0]);
        // Si no está en línea, lo buscamos offline
        if (target == null) {
            target = Bukkit.getOfflinePlayer(args[0]);
            // Verificamos si el jugador ha jugado antes
            if (!target.hasPlayedBefore() && !target.isOnline()) {
                Utils.msg(sender, "errors.player-not-found", "{target}", args[0]);
                return true;
            }
        }
        
        if (!eco.hasAccount(target)) {
            Utils.msg(sender, "errors.player-not-found", "{target}", args[0]);
            return true;
        }

        double balance = eco.getBalance(target);
        Utils.msg(sender, "money.balance-other", 
                  "{target}", target.getName() != null ? target.getName() : args[0], 
                  "{balance}", eco.format(balance));
        return true;
    }

    // ==========================================
    // LÓGICA ADMIN
    // ==========================================
    private boolean handleAdminMoney(CommandSender sender, String[] args) {
        if (!sender.hasPermission("monarch.admin.economy")) {
            Utils.msg(sender, "errors.no-permission");
            return true;
        }

        // Si faltan argumentos, solo enviamos mensaje de error breve o nada.
        if (args.length < 3) {
            Utils.msg(sender, "errors.no-arguments"); // Mensaje genérico de "faltan datos"
            return true;
        }

        String action = args[0].toLowerCase();
        
        // Obtener el jugador, primero intentamos si está en línea
        OfflinePlayer tempTarget = Bukkit.getPlayer(args[1]);
        if (tempTarget == null) {
            tempTarget = Bukkit.getOfflinePlayer(args[1]);
        }
        final OfflinePlayer target = tempTarget;

        if (!target.hasPlayedBefore() && !target.isOnline()) {
            Utils.msg(sender, "errors.player-not-found", "{target}", args[1]);
            return true;
        }
        
        double amount;

        try {
            amount = Double.parseDouble(args[2]);
        } catch (NumberFormatException e) {
            Utils.msg(sender, "errors.invalid-amount", "{amount}", args[2]);
            return true;
        }

        // Usamos (long)amount o eco.format() para evitar decimales visuales en el mensaje de éxito
        String amountVisual = eco.format(amount); 

        switch (action) {
            case "give":
                eco.depositPlayer(target, amount);
                Utils.msg(sender, "eco-admin.give-success", 
                          "{amount}", amountVisual, 
                          "{target}", target.getName());
                break;

            case "take":
                if (!eco.has(target, amount)) {
                    Utils.msg(sender, "eco-admin.take-fail-not-enough", 
                              "{amount}", amountVisual, 
                              "{target}", target.getName());
                    return true;
                }
                eco.withdrawPlayer(target, amount);
                Utils.msg(sender, "eco-admin.take-success", 
                          "{amount}", amountVisual, 
                          "{target}", target.getName());
                break;

            case "set":
                plugin.getDatabaseManager().setBalance(target.getUniqueId(), amount).thenRun(() -> {
                    if (target.getName() != null) {
                        plugin.getDatabaseManager().updateName(target.getUniqueId(), target.getName());
                    }
                    Utils.msg(sender, "eco-admin.set-success",
                            "{amount}", amountVisual,
                            "{target}", target.getName());
                });
                break;
        }
        return true;
    }

    // ==========================================
    // AUTOCOMPLETADO (TAB COMPLETER) - MEJORADO
    // ==========================================
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (command.getName().equalsIgnoreCase("pay")) {
            if (!sender.hasPermission("monarch.pay")) return Collections.emptyList();
            if (args.length == 1) return null; // Jugadores online
            if (args.length == 2) return Arrays.asList("10", "100", "500");
        }

        if (command.getName().equalsIgnoreCase("money")) {
            // Argumento 1: Jugadores + Comandos Admin
            if (args.length == 1) {
                // 1. Añadimos jugadores online siempre
                completions.addAll(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));

                // 2. Si es admin, añadimos TAMBIÉN los comandos
                if (sender.hasPermission("monarch.admin.economy")) {
                    completions.add("give");
                    completions.add("take");
                    completions.add("set");
                }
                return filter(completions, args[0]);
            }
            
            // Argumento 2: Si el anterior fue give/take/set, sugerimos jugadores
            if (args.length == 2 && sender.hasPermission("monarch.admin.economy")) {
                String prev = args[0].toLowerCase();
                if (prev.equals("give") || prev.equals("take") || prev.equals("set")) {
                    return null; // Null = Lista de jugadores de Bukkit
                }
            }

            // Argumento 3: Cantidades sugeridas
            if (args.length == 3 && sender.hasPermission("monarch.admin.economy")) {
                String prev = args[0].toLowerCase();
                if (prev.equals("give") || prev.equals("take") || prev.equals("set")) {
                    return Arrays.asList("100", "1000", "10000");
                }
            }
        }

        return Collections.emptyList();
    }

    private List<String> filter(List<String> list, String input) {
        String finalInput = input.toLowerCase();
        return list.stream()
                .filter(s -> s.toLowerCase().startsWith(finalInput))
                .collect(Collectors.toList());
    }
}