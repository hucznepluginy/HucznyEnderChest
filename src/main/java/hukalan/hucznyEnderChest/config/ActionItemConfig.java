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

    public ActionItemConfig(Material material, String displayName, List<String> lore, boolean glowing) {
        this.material = material != null ? material : Material.BARRIER;
        this.displayName = displayName != null ? displayName : "";
        this.lore = lore != null ? lore : Collections.emptyList();
        this.glowing = glowing;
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
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            String name = displayName;
            if (placeholders != null) {
                for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                    name = name.replace(entry.getKey(), entry.getValue());
                }
            }
            meta.setDisplayName(ChatUtil.color(name));

            List<String> coloredLore = new ArrayList<>();
            for (String line : lore) {
                String l = line;
                if (placeholders != null) {
                    for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                        l = l.replace(entry.getKey(), entry.getValue());
                    }
                }
                coloredLore.add(ChatUtil.color(l));
            }
            meta.setLore(coloredLore);

            if (glowing) {
                try {
                    meta.setEnchantmentGlintOverride(true);
                } catch (Throwable t) {
                    meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
                }
            }
            item.setItemMeta(meta);
        }
        return item;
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
