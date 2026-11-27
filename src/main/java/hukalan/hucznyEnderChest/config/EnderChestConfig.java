package hukalan.hucznyEnderChest.config;

import org.bukkit.Material;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EnderChestConfig {

    private final int chestId;
    private final String displayName;
    private final String title;
    private final List<String> loreUnlocked;
    private final List<String> loreLocked;
    private final String permissionNode;
    private final int size;
    private final Set<Integer> itemSlots;
    private final Map<Integer, Material> decorationSlots;
    private final Map<Integer, String> actionSlots;

    public EnderChestConfig(int chestId, String displayName, String title,
                            List<String> loreUnlocked, List<String> loreLocked,
                            String permissionNode, int size,
                            Set<Integer> itemSlots,
                            Map<Integer, Material> decorationSlots,
                            Map<Integer, String> actionSlots) {
        this.chestId = chestId;
        this.displayName = displayName != null ? displayName : ("&7Enderchest #" + chestId);
        this.title = title != null ? title : ("&7Otwarte: Enderchest #" + chestId);
        this.loreUnlocked = loreUnlocked != null ? loreUnlocked : Collections.emptyList();
        this.loreLocked = loreLocked != null ? loreLocked : Collections.emptyList();
        this.permissionNode = permissionNode != null ? permissionNode : "";
        this.size = (size >= 1 && size <= 6) ? size : 6;
        this.itemSlots = itemSlots != null ? itemSlots : Collections.emptySet();
        this.decorationSlots = decorationSlots != null ? decorationSlots : Collections.emptyMap();
        this.actionSlots = actionSlots != null ? actionSlots : Collections.emptyMap();
    }

    public int getChestId() {
        return chestId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getTitle() {
        return title;
    }

    public List<String> getLoreUnlocked() {
        return loreUnlocked;
    }

    public List<String> getLoreLocked() {
        return loreLocked;
    }

    public String getPermissionNode() {
        return permissionNode;
    }

    public int getSize() {
        return size;
    }

    public int getInventorySize() {
        return size * 9;
    }

    public Set<Integer> getItemSlots() {
        return itemSlots;
    }

    public Map<Integer, Material> getDecorationSlots() {
        return decorationSlots;
    }

    public Map<Integer, String> getActionSlots() {
        return actionSlots;
    }
}
