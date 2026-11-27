package hukalan.hucznyEnderChest.config;

import org.bukkit.Material;

import java.util.Collections;
import java.util.Map;

public class SelectorPageConfig {

    private final int pageIndex;
    private final String title;
    private final int size;
    private final Map<Integer, String> actionSlots;
    private final Map<Integer, Material> decorationSlots;
    private final Map<Integer, Integer> enderchestSlots;

    public SelectorPageConfig(int pageIndex, String title, int size,
                              Map<Integer, String> actionSlots,
                              Map<Integer, Material> decorationSlots,
                              Map<Integer, Integer> enderchestSlots) {
        this.pageIndex = pageIndex;
        this.title = title != null ? title : "&8Wybór Enderchest";
        this.size = (size >= 1 && size <= 6) ? size : 3;
        this.actionSlots = actionSlots != null ? actionSlots : Collections.emptyMap();
        this.decorationSlots = decorationSlots != null ? decorationSlots : Collections.emptyMap();
        this.enderchestSlots = enderchestSlots != null ? enderchestSlots : Collections.emptyMap();
    }

    public int getPageIndex() {
        return pageIndex;
    }

    public String getTitle() {
        return title;
    }

    public int getSize() {
        return size;
    }

    public int getInventorySize() {
        return size * 9;
    }

    public Map<Integer, String> getActionSlots() {
        return actionSlots;
    }

    public Map<Integer, Material> getDecorationSlots() {
        return decorationSlots;
    }

    public Map<Integer, Integer> getEnderchestSlots() {
        return enderchestSlots;
    }
}
