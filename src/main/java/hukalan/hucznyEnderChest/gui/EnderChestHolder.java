package hukalan.hucznyEnderChest.gui;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class EnderChestHolder implements InventoryHolder {

    private final UUID ownerUuid;
    private final String ownerName;
    private final int chestId;
    private final boolean viewingOther;
    private final boolean unlockMode;
    private final boolean modifyExempt;
    private final Map<String, Boolean> cachedPermissions;
    private final Set<Integer> itemSlots;
    private final Map<Integer, String> actionSlots;
    private final Set<Integer> decorationSlots;
    private Inventory inventory;

    public EnderChestHolder(UUID ownerUuid, String ownerName, int chestId, boolean viewingOther,
                            Set<Integer> itemSlots,
                            Map<Integer, String> actionSlots,
                            Set<Integer> decorationSlots) {
        this(ownerUuid, ownerName, chestId, viewingOther, false, false, Collections.emptyMap(), itemSlots, actionSlots, decorationSlots);
    }

    public EnderChestHolder(UUID ownerUuid, String ownerName, int chestId, boolean viewingOther,
                            boolean unlockMode,
                            boolean modifyExempt,
                            Map<String, Boolean> cachedPermissions,
                            Set<Integer> itemSlots,
                            Map<Integer, String> actionSlots,
                            Set<Integer> decorationSlots) {
        this.ownerUuid = ownerUuid;
        this.ownerName = ownerName;
        this.chestId = chestId;
        this.viewingOther = viewingOther;
        this.unlockMode = unlockMode;
        this.modifyExempt = modifyExempt;
        this.cachedPermissions = cachedPermissions != null ? cachedPermissions : Collections.emptyMap();
        this.itemSlots = itemSlots != null ? itemSlots : Collections.emptySet();
        this.actionSlots = actionSlots != null ? actionSlots : Collections.emptyMap();
        this.decorationSlots = decorationSlots != null ? decorationSlots : Collections.emptySet();
    }

    /**
     * Creates a thread-safe cloned snapshot of the chest's item slots on the main thread
     * so async serialization never touches live Bukkit ItemStack instances.
     */
    public static ItemStack[] snapshotContents(EnderChestHolder holder, Inventory inv) {
        ItemStack[] contents = new ItemStack[inv.getSize()];
        for (int i = 0; i < contents.length; i++) {
            if (holder.getItemSlots().contains(i)) {
                ItemStack item = inv.getItem(i);
                contents[i] = (item != null && item.getType() != Material.AIR)
                        ? item.clone()
                        : new ItemStack(Material.AIR);
            } else {
                contents[i] = new ItemStack(Material.AIR);
            }
        }
        return contents;
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public int getChestId() {
        return chestId;
    }

    public boolean isViewingOther() {
        return viewingOther;
    }

    public boolean isUnlockMode() {
        return unlockMode;
    }

    public boolean isModifyExempt() {
        return modifyExempt;
    }

    public Map<String, Boolean> getCachedPermissions() {
        return cachedPermissions;
    }

    public boolean getCachedPermission(String permissionNode) {
        if (permissionNode == null || permissionNode.trim().isEmpty()) return true;
        return cachedPermissions.getOrDefault(permissionNode, false);
    }

    public Set<Integer> getItemSlots() {
        return itemSlots;
    }

    public Map<Integer, String> getActionSlots() {
        return actionSlots;
    }

    public Set<Integer> getDecorationSlots() {
        return decorationSlots;
    }
}
