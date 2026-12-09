package hukalan.hucznyEnderChest.search;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One temporary search sign that still has to be restored to its original block.
 *
 * <p>Entries are written to {@code pending-signs.yml} the moment the sign is placed, so a block
 * that could not be restored during shutdown (server crash, kill or a Folia region that never runs
 * the scheduled task again) is cleaned up by
 * {@link SignSearchManager#restorePendingSigns()} on the next startup.</p>
 *
 * @param world name of the world the block lives in
 * @param x     block X coordinate
 * @param y     block Y coordinate
 * @param z     block Z coordinate
 * @param data  {@link org.bukkit.block.data.BlockData#getAsString(boolean)} of the original block
 */
public record PendingSignBlock(String world, int x, int y, int z, String data) {

    /** Stable identity of the block - used as the key of the in-memory pending map. */
    public String key() {
        return key(world, x, y, z);
    }

    public static String key(String world, int x, int y, int z) {
        return world + ';' + x + ';' + y + ';' + z;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("world", world);
        map.put("x", x);
        map.put("y", y);
        map.put("z", z);
        map.put("data", data);
        return map;
    }

    /**
     * @return the entry described by the YAML map, or {@code null} when the map is not usable
     *         (hand edited/corrupted file) - such entries are skipped instead of failing the load
     */
    public static PendingSignBlock fromMap(Map<?, ?> map) {
        if (map == null) return null;

        Object world = map.get("world");
        Object data = map.get("data");
        if (!(world instanceof String worldName) || worldName.isBlank()) return null;
        if (!(data instanceof String blockData) || blockData.isBlank()) return null;

        Object x = map.get("x");
        Object y = map.get("y");
        Object z = map.get("z");
        if (!(x instanceof Number xVal) || !(y instanceof Number yVal) || !(z instanceof Number zVal)) {
            return null;
        }

        return new PendingSignBlock(worldName, xVal.intValue(), yVal.intValue(), zVal.intValue(), blockData);
    }
}
