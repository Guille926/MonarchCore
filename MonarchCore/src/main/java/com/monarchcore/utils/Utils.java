package com.monarchcore.utils;

import org.bukkit.Bukkit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;

public class Utils {

    private static FileConfiguration messages;
    public static String PREFIX = "<gray>[<gold>Monarch</gold>]</gray> <gray>"; // Prefijo para logs de consola en formato MiniMessage

    // Se llama desde el Main al iniciar
    public static void setMessages(FileConfiguration config) {
        messages = config;
    }

    // Parsea MiniMessage a Component
    public static Component colorize(String text) {
        if (text == null) return Component.empty();
        return MiniMessage.miniMessage().deserialize(legacyToMiniMessage(text));
    }

    // Convierte el formato legacy (&) a MiniMessage (<color>)
    private static String legacyToMiniMessage(String legacyText) {
        return legacyText.replace('&', '§')
                         .replace("§0", "<black>").replace("§1", "<dark_blue>").replace("§2", "<dark_green>").replace("§3", "<dark_aqua>")
                         .replace("§4", "<dark_red>").replace("§5", "<dark_purple>").replace("§6", "<gold>").replace("§7", "<gray>")
                         .replace("§8", "<dark_gray>").replace("§9", "<blue>").replace("§a", "<green>").replace("§b", "<aqua>")
                         .replace("§c", "<red>").replace("§d", "<light_purple>").replace("§e", "<yellow>").replace("§f", "<white>")
                         .replace("§k", "<obfuscated>").replace("§l", "<b>").replace("§m", "<st>").replace("§n", "<u>").replace("§o", "<i>").replace("§r", "<reset>");
    }

    /**
     * Envía un mensaje a la consola con prefijo
     */
    public static void log(String message) {
        Bukkit.getConsoleSender().sendMessage(colorize(PREFIX + message));
    }

    /**
     * Envía un mensaje desde messages.yml con soporte de placeholders.
     */
    public static void msg(CommandSender sender, String path, String... placeholders) {
        if (sender == null || path == null) return;

        // Obtener mensaje del config
        String message = "";
        
        if (messages != null && messages.contains(path)) {
            message = messages.getString(path);
        } else {
            // Fallback si no existe el mensaje en el YML
            sender.sendMessage(colorize("<red>Error: Mensaje faltante en messages.yml (" + path + ")"));
            return;
        }

        // Reemplazar placeholders (pares: "{key}", "value")
        for (int i = 0; i < placeholders.length; i += 2) {
            if (i + 1 < placeholders.length) {
                String key = placeholders[i];
                String value = placeholders[i + 1];
                if (value != null && message != null) {
                    message = message.replace(key, value);
                }
            }
        }

        sender.sendMessage(colorize(message));
    }

    /**
     * [RECUPERADO] Envía un mensaje directo (texto plano) sin buscar en config.
     * Útil para listas dinámicas generadas en código.
     */
    public static void msgNoPrefix(CommandSender sender, String message) {
        if (sender != null && message != null) {
            sender.sendMessage(colorize(message));
        }
    }
}