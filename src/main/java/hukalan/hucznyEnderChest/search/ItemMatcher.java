package hukalan.hucznyEnderChest.search;

import hukalan.hucznyEnderChest.config.EnderChestConfig;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

public final class ItemMatcher {

    private ItemMatcher() {}

    public record SearchCriteria(
            String queryRaw,
            String queryLower,
            ItemStack strictReference,
            boolean strict,
            boolean seeInsideShulker
    ) {
        public static SearchCriteria fromPhrase(String phrase, boolean strict, boolean seeInsideShulker) {
            String trimmed = phrase == null ? "" : phrase.trim();
            return new SearchCriteria(trimmed, trimmed.toLowerCase(Locale.ROOT), null, strict, seeInsideShulker);
        }

        public static SearchCriteria fromHandItem(ItemStack handItem, boolean strict, boolean seeInsideShulker) {
            if (strict) {
                return new SearchCriteria("", "", handItem.clone(), true, seeInsideShulker);
            }
            String phrase = handItem.getType().getKey().getKey();
            if (handItem.hasItemMeta()) {
                ItemMeta meta = handItem.getItemMeta();
                if (meta != null && meta.hasDisplayName()) {
                    String stripped = ChatColor.stripColor(meta.getDisplayName());
                    if (stripped != null && !stripped.trim().isEmpty()) {
                        phrase = stripped.trim();
                    }
                }
            }
            return new SearchCriteria(phrase, phrase.toLowerCase(Locale.ROOT), null, false, seeInsideShulker);
        }
    }

    public record ItemMatch(
            int chestId,
            String chestDisplayName,
            String slotLabel,
            ItemStack item
    ) {}

    public static List<ItemMatch> scanChest(int chestId, EnderChestConfig chestConfig, String playerName,
                                            ItemStack[] contents, SearchCriteria criteria) {
        if (contents == null || contents.length == 0) return Collections.emptyList();

        List<ItemMatch> matches = new ArrayList<>();
        String chestName = formatEnderchestName(chestConfig, chestId, playerName);

        if (chestConfig != null && !chestConfig.getItemSlots().isEmpty()) {
            List<Integer> sortedSlots = new ArrayList<>(chestConfig.getItemSlots());
            Collections.sort(sortedSlots);
            for (int slot : sortedSlots) {
                if (slot >= 0 && slot < contents.length) {
                    inspectSlot(chestId, chestName, String.valueOf(slot), contents[slot], criteria, matches, false);
                }
            }
        } else {
            for (int slot = 0; slot < contents.length; slot++) {
                inspectSlot(chestId, chestName, String.valueOf(slot), contents[slot], criteria, matches, false);
            }
        }

        return matches;
    }

    private static void inspectSlot(int chestId, String chestName, String slotLabel, ItemStack item,
                                    SearchCriteria criteria, List<ItemMatch> matches, boolean insideShulker) {
        if (item == null || item.getType() == Material.AIR) return;

        if (matches(item, criteria)) {
            matches.add(new ItemMatch(chestId, chestName, slotLabel, item));
        }

        // Only inspect inside Shulker Boxes when explicitly enabled (admin -seeinsideshulker flag)
        if (criteria.seeInsideShulker() && !insideShulker && isShulkerBox(item.getType())) {
            try {
                if (item.hasItemMeta() && item.getItemMeta() instanceof BlockStateMeta bsm
                        && bsm.getBlockState() instanceof ShulkerBox shulkerBox) {
                    ItemStack[] inner = shulkerBox.getInventory().getContents();
                    for (int subSlot = 0; subSlot < inner.length; subSlot++) {
                        ItemStack subItem = inner[subSlot];
                        if (subItem != null && subItem.getType() != Material.AIR) {
                            inspectSlot(chestId, chestName, slotLabel + " (Shulker #" + subSlot + ")",
                                    subItem, criteria, matches, true);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    public static boolean matches(ItemStack candidate, SearchCriteria criteria) {
        if (candidate == null || candidate.getType() == Material.AIR || criteria == null) {
            return false;
        }

        if (criteria.strict()) {
            if (criteria.strictReference() != null) {
                return candidate.isSimilar(criteria.strictReference());
            }
            if (criteria.queryLower().isEmpty()) {
                return false;
            }
            String fullKey = candidate.getType().getKey().toString().toLowerCase(Locale.ROOT);
            String shortKey = candidate.getType().getKey().getKey().toLowerCase(Locale.ROOT);
            String spacedKey = shortKey.replace('_', ' ');

            boolean idExact = fullKey.equals(criteria.queryLower())
                    || shortKey.equals(criteria.queryLower())
                    || spacedKey.equals(criteria.queryLower());
            if (idExact && !candidate.hasItemMeta()) {
                return true;
            }

            if (candidate.hasItemMeta()) {
                ItemMeta meta = candidate.getItemMeta();
                if (meta != null && meta.hasDisplayName()) {
                    String rawName = meta.getDisplayName();
                    String stripped = ChatColor.stripColor(rawName);
                    if (stripped != null && stripped.equals(criteria.queryRaw())) {
                        return true;
                    }
                    if (rawName != null && rawName.equals(criteria.queryRaw())) {
                        return true;
                    }
                }
            }
            return false;
        }

        String q = criteria.queryLower();
        if (q.isEmpty()) return false;

        String fullKey = candidate.getType().getKey().toString().toLowerCase(Locale.ROOT);
        String spacedKey = candidate.getType().getKey().getKey().toLowerCase(Locale.ROOT).replace('_', ' ');
        if (fullKey.contains(q) || spacedKey.contains(q)) {
            return true;
        }

        if (candidate.hasItemMeta()) {
            ItemMeta meta = candidate.getItemMeta();
            if (meta != null && meta.hasDisplayName()) {
                String stripped = ChatColor.stripColor(meta.getDisplayName());
                if (stripped != null && !stripped.isEmpty() && stripped.toLowerCase(Locale.ROOT).contains(q)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isShulkerBox(Material mat) {
        return mat == Material.SHULKER_BOX || (mat != null && mat.name().endsWith("_SHULKER_BOX"));
    }

    public static String formatItemName(ItemStack item) {
        if (item == null) return "";
        if (item.hasItemMeta()) {
            ItemMeta meta = item.getItemMeta();
            if (meta != null && meta.hasDisplayName() && !meta.getDisplayName().isEmpty()) {
                return meta.getDisplayName() + "&r";
            }
        }
        String raw = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        StringBuilder sb = new StringBuilder(raw.length());
        boolean capNext = true;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ') {
                capNext = true;
                sb.append(c);
            } else if (capNext) {
                sb.append(Character.toUpperCase(c));
                capNext = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String formatItemId(ItemStack item) {
        return item == null ? "" : item.getType().getKey().toString();
    }

    public static String formatEnderchestName(EnderChestConfig cfg, int chestId, String playerName) {
        String safePlayer = playerName != null ? playerName : "";
        if (cfg == null) {
            return "Enderchest #" + chestId;
        }
        return cfg.getDisplayName()
                .replace("{ID}", String.valueOf(chestId))
                .replace("{PLAYER}", safePlayer)
                .replace("%player%", safePlayer);
    }

    public static String applyMatchPlaceholders(String template, ItemMatch match) {
        if (template == null) return "";
        return template
                .replace("%item_name%", formatItemName(match.item()))
                .replace("%item_id%", formatItemId(match.item()))
                .replace("%enderchest_id%", String.valueOf(match.chestId()))
                .replace("%enderchest_name%", match.chestDisplayName())
                .replace("%slot%", match.slotLabel())
                .replace("%lot%", match.slotLabel());
    }
}
