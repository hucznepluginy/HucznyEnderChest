package hukalan.hucznyEnderChest.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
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
    private final Set<Integer> itemSlots;
    private final Map<Integer, String> actionSlots;
    private final Set<Integer> decorationSlots;
    private Inventory inventory;

    public EnderChestHolder(UUID ownerUuid, String ownerName, int chestId, boolean viewingOther,
                            Set<Integer> itemSlots,
                            Map<Integer, String> actionSlots,
                            Set<Integer> decorationSlots) {
        this(ownerUuid, ownerName, chestId, viewingOther, false, itemSlots, actionSlots, decorationSlots);
    }

    public EnderChestHolder(UUID ownerUuid, String ownerName, int chestId, boolean viewingOther,
                            boolean unlockMode,
                            Set<Integer> itemSlots,
                            Map<Integer, String> actionSlots,
                            Set<Integer> decorationSlots) {
        this.ownerUuid = ownerUuid;
        this.ownerName = ownerName;
        this.chestId = chestId;
        this.viewingOther = viewingOther;
        this.unlockMode = unlockMode;
        this.itemSlots = itemSlots != null ? itemSlots : Collections.emptySet();
        this.actionSlots = actionSlots != null ? actionSlots : Collections.emptyMap();
        this.decorationSlots = decorationSlots != null ? decorationSlots : Collections.emptySet();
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
