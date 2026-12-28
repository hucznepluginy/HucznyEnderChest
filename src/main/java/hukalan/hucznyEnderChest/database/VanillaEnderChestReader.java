package hukalan.hucznyEnderChest.database;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;

import java.io.*;
import java.lang.reflect.Method;
import java.util.*;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

/**
 * Reads vanilla Minecraft EnderChest contents from the main world's playerdata/<uuid>.dat files
 * using a lightweight pure-Java GZIP + binary NBT parser (no NMS required).
 */
public final class VanillaEnderChestReader {

    private static final byte TAG_END = 0;
    private static final byte TAG_BYTE = 1;
    private static final byte TAG_SHORT = 2;
    private static final byte TAG_INT = 3;
    private static final byte TAG_LONG = 4;
    private static final byte TAG_FLOAT = 5;
    private static final byte TAG_DOUBLE = 6;
    private static final byte TAG_BYTE_ARRAY = 7;
    private static final byte TAG_STRING = 8;
    private static final byte TAG_LIST = 9;
    private static final byte TAG_COMPOUND = 10;
    private static final byte TAG_INT_ARRAY = 11;
    private static final byte TAG_LONG_ARRAY = 12;

    private VanillaEnderChestReader() {}

    public static Map<UUID, ItemStack[]> readAllFromWorld(File worldFolder, int targetSlots, Logger log) {
        Map<UUID, ItemStack[]> result = new LinkedHashMap<>();
        if (worldFolder == null) return result;

        File playerDataDir = new File(worldFolder, "playerdata");
        if (!playerDataDir.isDirectory()) {
            if (log != null) {
                log.warning("[VanillaMigration] No playerdata folder at " + playerDataDir.getAbsolutePath());
            }
            return result;
        }

        File[] files = playerDataDir.listFiles((dir, name) -> name.endsWith(".dat"));
        if (files == null) return result;
        if (log != null) {
            log.info("[VanillaMigration] Scanning " + files.length + " player data file(s) in "
                    + playerDataDir.getAbsolutePath());
        }

        int allocSize = Math.max(27, targetSlots);
        for (File datFile : files) {
            String rawName = datFile.getName();
            String uuidStr = rawName.substring(0, rawName.length() - 4);
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException e) {
                continue;
            }

            try {
                ItemStack[] items = readPlayerDat(datFile, allocSize);
                if (items != null) {
                    result.put(uuid, items);
                }
            } catch (Exception e) {
                if (log != null) {
                    log.warning("[VanillaMigration] Failed to read " + rawName + ": " + e.getMessage());
                }
            }
        }
        if (log != null) {
            log.info("[VanillaMigration] " + result.size() + " of " + files.length
                    + " player(s) have items in their vanilla enderchest.");
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static ItemStack[] readPlayerDat(File datFile, int allocSize) throws IOException {
        Map<String, Object> root;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(datFile))))) {
            byte rootType = in.readByte();
            if (rootType != TAG_COMPOUND) return null;
            in.readUTF(); // root compound name
            root = (Map<String, Object>) readPayload(in, TAG_COMPOUND);
        }

        Object rawEnderItems = root.get("EnderItems");
        if (!(rawEnderItems instanceof List<?>) || ((List<?>) rawEnderItems).isEmpty()) {
            return null;
        }
        List<?> list = (List<?>) rawEnderItems;

        ItemStack[] contents = new ItemStack[allocSize];
        for (int i = 0; i < allocSize; i++) {
            contents[i] = new ItemStack(Material.AIR);
        }

        boolean hasAny = false;
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?>)) continue;
            Map<?, ?> itemMap = (Map<?, ?>) entry;
            int slot = toInt(itemMap.get("Slot"), -1);
            if (slot < 0 || slot >= allocSize) continue;

            ItemStack item = parseItemCompound((Map<String, Object>) itemMap);
            if (item != null && item.getType() != Material.AIR) {
                contents[slot] = item;
                hasAny = true;
            }
        }
        return hasAny ? contents : null;
    }

    @SuppressWarnings({"unchecked", "deprecation"})
    private static ItemStack parseItemCompound(Map<String, Object> map) {
        Object idObj = map.get("id");
        if (!(idObj instanceof String) || ((String) idObj).isEmpty()) return null;
        String id = (String) idObj;

        Material mat = Material.matchMaterial(id);
        if (mat == null || mat == Material.AIR) return null;

        int count = toInt(map.get("count"), -1);
        if (count <= 0) count = toInt(map.get("Count"), 1);
        if (count <= 0) count = 1;

        Object componentsObj = map.get("components");
        if (componentsObj instanceof Map<?, ?> && !((Map<?, ?>) componentsObj).isEmpty()) {
            Map<?, ?> components = (Map<?, ?>) componentsObj;
            try {
                String snbt = mapToComponentBracket((Map<String, Object>) components);
                ItemStack stack = createItemStackFromComponents(id + snbt);
                if (stack != null) {
                    stack.setAmount(count);
                    return stack;
                }
            } catch (Throwable ignored) {}
        }

        Object tagObj = map.get("tag");
        if (tagObj instanceof Map<?, ?> && !((Map<?, ?>) tagObj).isEmpty()) {
            Map<?, ?> tag = (Map<?, ?>) tagObj;
            try {
                ItemStack base = new ItemStack(mat, count);
                return Bukkit.getUnsafe().modifyItemStack(base, toSnbt(tag));
            } catch (Throwable ignored) {}
        }

        return new ItemStack(mat, count);
    }

    /**
     * {@code ItemFactory#createItemStack(String)} (the 1.20.5+ item components syntax) does not
     * exist in the 1.16.5 API the legacy artifact is compiled against, so it is called
     * reflectively. On older servers the {@code components} NBT tag does not exist anyway and the
     * caller falls back to the classic {@code tag} handling.
     */
    private static ItemStack createItemStackFromComponents(String itemDescription) {
        try {
            ItemFactory factory = Bukkit.getItemFactory();
            Method method = ItemFactory.class.getMethod("createItemStack", String.class);
            Object result = method.invoke(factory, itemDescription);
            return result instanceof ItemStack ? (ItemStack) result : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object readPayload(DataInputStream in, byte type) throws IOException {
        switch (type) {
            case TAG_BYTE:
                return in.readByte();
            case TAG_SHORT:
                return in.readShort();
            case TAG_INT:
                return in.readInt();
            case TAG_LONG:
                return in.readLong();
            case TAG_FLOAT:
                return in.readFloat();
            case TAG_DOUBLE:
                return in.readDouble();
            case TAG_BYTE_ARRAY: {
                int len = in.readInt();
                byte[] arr = new byte[len];
                in.readFully(arr);
                return new NbtByteArray(arr);
            }
            case TAG_STRING:
                return in.readUTF();
            case TAG_LIST: {
                byte elemType = in.readByte();
                int len = in.readInt();
                List<Object> list = new ArrayList<>(Math.max(0, len));
                for (int i = 0; i < len; i++) {
                    list.add(readPayload(in, elemType));
                }
                return list;
            }
            case TAG_COMPOUND: {
                Map<String, Object> map = new LinkedHashMap<>();
                while (true) {
                    byte childType = in.readByte();
                    if (childType == TAG_END) break;
                    String name = in.readUTF();
                    map.put(name, readPayload(in, childType));
                }
                return map;
            }
            case TAG_INT_ARRAY: {
                int len = in.readInt();
                int[] arr = new int[len];
                for (int i = 0; i < len; i++) arr[i] = in.readInt();
                return new NbtIntArray(arr);
            }
            case TAG_LONG_ARRAY: {
                int len = in.readInt();
                long[] arr = new long[len];
                for (int i = 0; i < len; i++) arr[i] = in.readLong();
                return new NbtLongArray(arr);
            }
            default:
                throw new IOException("Unknown NBT tag type: " + type);
        }
    }

    private static String mapToComponentBracket(Map<String, Object> components) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, Object> entry : components.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(entry.getKey()).append('=').append(toSnbt(entry.getValue()));
        }
        sb.append(']');
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static String toSnbt(Object val) {
        if (val instanceof Byte) return val + "b";
        if (val instanceof Short) return val + "s";
        if (val instanceof Integer) return String.valueOf(val);
        if (val instanceof Long) return val + "L";
        if (val instanceof Float) return val + "f";
        if (val instanceof Double) return val + "d";
        if (val instanceof String) return quoteSnbtString((String) val);
        if (val instanceof NbtByteArray) {
            byte[] data = ((NbtByteArray) val).data;
            StringBuilder sb = new StringBuilder("[B;");
            for (int i = 0; i < data.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(data[i]).append('b');
            }
            return sb.append(']').toString();
        }
        if (val instanceof NbtIntArray) {
            int[] data = ((NbtIntArray) val).data;
            StringBuilder sb = new StringBuilder("[I;");
            for (int i = 0; i < data.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(data[i]);
            }
            return sb.append(']').toString();
        }
        if (val instanceof NbtLongArray) {
            long[] data = ((NbtLongArray) val).data;
            StringBuilder sb = new StringBuilder("[L;");
            for (int i = 0; i < data.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(data[i]).append('L');
            }
            return sb.append(']').toString();
        }
        if (val instanceof List<?>) {
            List<?> list = (List<?>) val;
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(toSnbt(list.get(i)));
            }
            return sb.append(']').toString();
        }
        if (val instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) val;
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<Object, Object>) map).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(quoteSnbtKey(String.valueOf(e.getKey()))).append(':').append(toSnbt(e.getValue()));
            }
            return sb.append('}').toString();
        }
        return String.valueOf(val);
    }

    private static String quoteSnbtKey(String key) {
        if (key.matches("[A-Za-z0-9_+.-]+")) return key;
        return quoteSnbtString(key);
    }

    private static String quoteSnbtString(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static int toInt(Object obj, int fallback) {
        return obj instanceof Number ? ((Number) obj).intValue() : fallback;
    }

    /** NBT byte array marker (plain classes instead of records keep this Java 8 compatible). */
    private static final class NbtByteArray {
        final byte[] data;

        NbtByteArray(byte[] data) {
            this.data = data;
        }
    }

    /** NBT int array marker. */
    private static final class NbtIntArray {
        final int[] data;

        NbtIntArray(int[] data) {
            this.data = data;
        }
    }

    /** NBT long array marker. */
    private static final class NbtLongArray {
        final long[] data;

        NbtLongArray(long[] data) {
            this.data = data;
        }
    }
}
