package hukalan.hucznyEnderChest.config;

import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ActionItemConfig {

    private final Material material;
    private final String displayName;
    private final List<String> lore;
    private final boolean glowing;

    /** Pre-coloured at load time so opening a GUI never re-runs the colour parser. */
    private final String coloredName;
    private final List<String> coloredLore;
    private final boolean hasPlaceholders;

    /** Cached prototype; {@link #createItemStack(Map)} returns clones of it. */
    private volatile ItemStack prototype;

    public ActionItemConfig(Material material, String displayName, List<String> lore, boolean glowing) {
        this.material = material != null ? material : Material.BARRIER;
        this.displayName = displayName != null ? displayName : "";
        this.lore = lore != null ? List.copyOf(lore) : Collections.emptyList();
        this.glowing = glowing;

        this.coloredName = ChatUtil.color(this.displayName);
        boolean placeholders = containsPlaceholder(this.displayName);
        List<String> loreBuffer = new ArrayList<>(this.lore.size());
        for (String line : this.lore) {
            String safeLine = line != null ? line : "";
            placeholders |= containsPlaceholder(safeLine);
            loreBuffer.add(ChatUtil.color(safeLine));
        }
        this.coloredLore = List.copyOf(loreBuffer);
        this.hasPlaceholders = placeholders;
    }

    public static ActionItemConfig fromSection(ConfigurationSection section, Material defaultMaterial, String defaultName) {
        if (section == null) {
            return new ActionItemConfig(defaultMaterial, defaultName, Collections.emptyList(), false);
        }
        String matName = section.getString("material");
        Material mat = null;
        if (matName != null) {
            mat = Material.matchMaterial(matName.trim().toUpperCase());
        }
        if (mat == null) mat = defaultMaterial;

        String name = section.getString("displayname", defaultName);
        List<String> lore = section.getStringList("lore");
        boolean glowing = section.getBoolean("glowing", false);

        return new ActionItemConfig(mat, name, lore, glowing);
    }

    public ItemStack createItemStack(Map<String, String> placeholders) {
        if (placeholders == null || placeholders.isEmpty() || !hasPlaceholders) {
            return prototype().clone();
        }
        return build(placeholders);
    }

    private ItemStack prototype() {
        ItemStack cached = this.prototype;
        if (cached == null) {
            cached = build(null);
            this.prototype = cached;
        }
        return cached;
    }

    private ItemStack build(Map<String, String> placeholders) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }

        String name = coloredName;
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    name = name.replace(entry.getKey(), entry.getValue());
                }
            }
        }
        // Placeholder values are config/live data and may contain colour codes themselves
        meta.setDisplayName(placeholders == null ? name : ChatUtil.color(name));

        if (coloredLore.isEmpty() || placeholders == null) {
            meta.setLore(coloredLore);
        } else {
            List<String> lines = new ArrayList<>(coloredLore.size());
            for (String line : coloredLore) {
                String formatted = line;
                for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        formatted = formatted.replace(entry.getKey(), entry.getValue());
                    }
                }
                lines.add(ChatUtil.color(formatted));
            }
            meta.setLore(lines);
        }

        if (glowing) {
            try {
                meta.setEnchantmentGlintOverride(true);
            } catch (Throwable t) {
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    private static boolean containsPlaceholder(String text) {
        return text != null && text.indexOf('%') >= 0;
    }

    public Material getMaterial() {
        return material;
    }

    public String getDisplayName() {
        return displayName;
    }

    public List<String> getLore() {
        return lore;
    }

    public boolean isGlowing() {
        return glowing;
    }
}
