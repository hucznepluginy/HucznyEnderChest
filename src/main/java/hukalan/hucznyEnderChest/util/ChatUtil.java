package hukalan.hucznyEnderChest.util;

import net.md_5.bungee.api.ChatColor;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatUtil {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");

    public static String color(String text) {
        if (text == null) return "";
        Matcher matcher = HEX_PATTERN.matcher(text);
        StringBuilder buffer = new StringBuilder();
        while (matcher.find()) {
            String hex = matcher.group(1);
            matcher.appendReplacement(buffer, ChatColor.of("#" + hex).toString());
        }
        matcher.appendTail(buffer);
        return ChatColor.translateAlternateColorCodes('&', buffer.toString());
    }

    public static void sendMessage(CommandSender sender, String message) {
        if (sender == null || message == null) return;
        String trimmed = message.trim();
        if (trimmed.isEmpty()) return;
        sender.sendMessage(color(message));
    }

    public static void sendMessages(CommandSender sender, List<String> messages) {
        if (sender == null || messages == null || messages.isEmpty()) return;
        for (String msg : messages) {
            if (msg != null && !msg.isEmpty()) {
                sender.sendMessage(color(msg));
            }
        }
    }
}
