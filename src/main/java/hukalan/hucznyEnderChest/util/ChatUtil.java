package hukalan.hucznyEnderChest.util;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatUtil {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern LINK_PATTERN = Pattern.compile("\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)");

    /** Bounded cache: GUI titles/lores are translated on every menu open. */
    private static final int COLOR_CACHE_LIMIT = 2048;
    private static final int COLOR_CACHE_MAX_LENGTH = 256;
    private static final java.util.Map<String, String> COLOR_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    public static String color(String text) {
        if (text == null) return "";
        if (text.length() <= COLOR_CACHE_MAX_LENGTH) {
            String cached = COLOR_CACHE.get(text);
            if (cached != null) {
                return cached;
            }
            String translated = translateColors(text);
            if (COLOR_CACHE.size() >= COLOR_CACHE_LIMIT) {
                COLOR_CACHE.clear();
            }
            COLOR_CACHE.put(text, translated);
            return translated;
        }
        return translateColors(text);
    }

    private static String translateColors(String text) {
        Matcher matcher = HEX_PATTERN.matcher(text);
        // StringBuffer (not StringBuilder): Matcher#appendReplacement(StringBuffer, String) is the
        // only overload available on Java 8, the StringBuilder one was added in Java 9.
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String hex = matcher.group(1);
            matcher.appendReplacement(buffer, ChatColor.of("#" + hex).toString());
        }
        matcher.appendTail(buffer);
        return ChatColor.translateAlternateColorCodes('&', buffer.toString());
    }

    /**
     * Clears the colour cache (used after {@code /aec reload}).
     */
    public static void clearCache() {
        COLOR_CACHE.clear();
    }

    public static void sendMessage(CommandSender sender, String message) {
        if (sender == null || message == null) return;
        String trimmed = message.trim();
        if (trimmed.isEmpty()) return;

        if (message.contains("](")) {
            if (sender instanceof Player) {
                ((Player) sender).spigot().sendMessage(parseLinks(message));
            } else {
                sender.sendMessage(color(stripMarkdownLinks(message)));
            }
            return;
        }

        sender.sendMessage(color(message));
    }

    public static void sendMessages(CommandSender sender, List<String> messages) {
        if (sender == null || messages == null || messages.isEmpty()) return;
        for (String msg : messages) {
            if (msg != null && !msg.isEmpty()) {
                sendMessage(sender, msg);
            }
        }
    }

    private static BaseComponent[] parseLinks(String message) {
        List<BaseComponent> components = new ArrayList<>();
        Matcher matcher = LINK_PATTERN.matcher(message);
        int lastEnd = 0;
        String inheritedColors = "";

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                String beforeColored = inheritedColors + color(message.substring(lastEnd, matcher.start()));
                for (BaseComponent c : TextComponent.fromLegacyText(beforeColored)) {
                    components.add(c);
                }
                inheritedColors = org.bukkit.ChatColor.getLastColors(beforeColored);
            }

            String label = matcher.group(1);
            String url = matcher.group(2);
            String labelColored = inheritedColors + color(label);
            ClickEvent clickEvent = new ClickEvent(ClickEvent.Action.OPEN_URL, url);
            HoverEvent hoverEvent = new HoverEvent(
                    HoverEvent.Action.SHOW_TEXT,
                    new Text(TextComponent.fromLegacyText(color("&7" + url)))
            );

            for (BaseComponent c : TextComponent.fromLegacyText(labelColored)) {
                c.setClickEvent(clickEvent);
                c.setHoverEvent(hoverEvent);
                components.add(c);
            }

            lastEnd = matcher.end();
        }

        if (lastEnd < message.length()) {
            String tailColored = inheritedColors + color(message.substring(lastEnd));
            for (BaseComponent c : TextComponent.fromLegacyText(tailColored)) {
                components.add(c);
            }
        }

        return components.toArray(new BaseComponent[0]);
    }

    private static String stripMarkdownLinks(String message) {
        return LINK_PATTERN.matcher(message).replaceAll("$1 ($2)");
    }
}
