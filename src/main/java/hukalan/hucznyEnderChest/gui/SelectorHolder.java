package hukalan.hucznyEnderChest.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;

public class SelectorHolder implements InventoryHolder {

    private final UUID targetUuid;
    private final String targetName;
    private final int pageIndex;
    private final boolean viewingOther;
    private final boolean unlockMode;
    private final Map<String, Boolean> cachedPermissions;
    private Inventory inventory;

    public SelectorHolder(UUID targetUuid, String targetName, int pageIndex, boolean viewingOther) {
        this(targetUuid, targetName, pageIndex, viewingOther, false, Collections.emptyMap());
    }

    public SelectorHolder(UUID targetUuid, String targetName, int pageIndex, boolean viewingOther, boolean unlockMode,
                          Map<String, Boolean> cachedPermissions) {
        this.targetUuid = targetUuid;
        this.targetName = targetName;
        this.pageIndex = pageIndex;
        this.viewingOther = viewingOther;
        this.unlockMode = unlockMode;
        this.cachedPermissions = cachedPermissions != null ? cachedPermissions : Collections.emptyMap();
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    public UUID getTargetUuid() {
        return targetUuid;
    }

    public String getTargetName() {
        return targetName;
    }

    public int getPageIndex() {
        return pageIndex;
    }

    public boolean isViewingOther() {
        return viewingOther;
    }

    public boolean isUnlockMode() {
        return unlockMode;
    }

    public Map<String, Boolean> getCachedPermissions() {
        return cachedPermissions;
    }

    public boolean getCachedPermission(String permissionNode) {
        if (permissionNode == null || permissionNode.trim().isEmpty()) return true;
        return cachedPermissions.getOrDefault(permissionNode, false);
    }
}
