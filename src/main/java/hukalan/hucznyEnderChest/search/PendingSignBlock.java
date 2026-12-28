package hukalan.hucznyEnderChest.search;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * One temporary search sign that still has to be restored to its original block.
 *
 * <p>Entries are written to {@code pending-signs.yml} the moment the sign is placed, so a block
 * that could not be restored during shutdown (server crash, kill or a Folia region that never runs
 * the scheduled task again) is cleaned up by
 * {@link SignSearchManager#restorePendingSigns()} on the next startup.</p>
 *
 * <p>Written as an immutable value class (instead of a {@code record}) so the same source compiles
 * down to Java 8 bytecode for the legacy artifact.</p>
 */
public final class PendingSignBlock {

    private final String world;
    private final int x;
    private final int y;
    private final int z;
    private final String data;

    /**
     * @param world name of the world the block lives in
     * @param x     block X coordinate
     * @param y     block Y coordinate
     * @param z     block Z coordinate
     * @param data  {@link org.bukkit.block.data.BlockData#getAsString(boolean)} of the original block
     */
    public PendingSignBlock(String world, int x, int y, int z, String data) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.data = data;
    }

    public String world() {
        return world;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public String data() {
        return data;
    }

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
        if (!(world instanceof String) || ((String) world).trim().isEmpty()) return null;
        if (!(data instanceof String) || ((String) data).trim().isEmpty()) return null;

        Object x = map.get("x");
        Object y = map.get("y");
        Object z = map.get("z");
        if (!(x instanceof Number) || !(y instanceof Number) || !(z instanceof Number)) {
            return null;
        }

        return new PendingSignBlock((String) world, ((Number) x).intValue(), ((Number) y).intValue(),
                ((Number) z).intValue(), (String) data);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PendingSignBlock)) return false;
        PendingSignBlock other = (PendingSignBlock) o;
        return x == other.x && y == other.y && z == other.z
                && Objects.equals(world, other.world)
                && Objects.equals(data, other.data);
    }

    @Override
    public int hashCode() {
        return Objects.hash(world, x, y, z, data);
    }

    @Override
    public String toString() {
        return "PendingSignBlock[world=" + world + ", x=" + x + ", y=" + y + ", z=" + z
                + ", data=" + data + "]";
    }
}
