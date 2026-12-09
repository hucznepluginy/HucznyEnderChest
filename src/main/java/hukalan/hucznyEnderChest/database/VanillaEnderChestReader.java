package hukalan.hucznyEnderChest.database;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.io.*;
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
        if (!(rawEnderItems instanceof List<?> list) || list.isEmpty()) {
            return null;
        }

        ItemStack[] contents = new ItemStack[allocSize];
        for (int i = 0; i < allocSize; i++) {
            contents[i] = new ItemStack(Material.AIR);
        }

        boolean hasAny = false;
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> itemMap)) continue;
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
        if (!(idObj instanceof String id) || id.isEmpty()) return null;

        Material mat = Material.matchMaterial(id);
        if (mat == null || mat == Material.AIR) return null;

        int count = toInt(map.get("count"), -1);
        if (count <= 0) count = toInt(map.get("Count"), 1);
        if (count <= 0) count = 1;

        Object componentsObj = map.get("components");
        if (componentsObj instanceof Map<?, ?> components && !components.isEmpty()) {
            try {
                String snbt = mapToComponentBracket((Map<String, Object>) components);
                ItemStack stack = Bukkit.getItemFactory().createItemStack(id + snbt);
                stack.setAmount(count);
                return stack;
            } catch (Throwable ignored) {}
        }

        Object tagObj = map.get("tag");
        if (tagObj instanceof Map<?, ?> tag && !tag.isEmpty()) {
            try {
                ItemStack base = new ItemStack(mat, count);
                return Bukkit.getUnsafe().modifyItemStack(base, toSnbt(tag));
            } catch (Throwable ignored) {}
        }

        return new ItemStack(mat, count);
    }

    private static Object readPayload(DataInputStream in, byte type) throws IOException {
        return switch (type) {
            case TAG_BYTE -> in.readByte();
            case TAG_SHORT -> in.readShort();
            case TAG_INT -> in.readInt();
            case TAG_LONG -> in.readLong();
            case TAG_FLOAT -> in.readFloat();
            case TAG_DOUBLE -> in.readDouble();
            case TAG_BYTE_ARRAY -> {
                int len = in.readInt();
                byte[] arr = new byte[len];
                in.readFully(arr);
                yield new NbtByteArray(arr);
            }
            case TAG_STRING -> in.readUTF();
            case TAG_LIST -> {
                byte elemType = in.readByte();
                int len = in.readInt();
                List<Object> list = new ArrayList<>(Math.max(0, len));
                for (int i = 0; i < len; i++) {
                    list.add(readPayload(in, elemType));
                }
                yield list;
            }
            case TAG_COMPOUND -> {
                Map<String, Object> map = new LinkedHashMap<>();
                while (true) {
                    byte childType = in.readByte();
                    if (childType == TAG_END) break;
                    String name = in.readUTF();
                    map.put(name, readPayload(in, childType));
                }
                yield map;
            }
            case TAG_INT_ARRAY -> {
                int len = in.readInt();
                int[] arr = new int[len];
                for (int i = 0; i < len; i++) arr[i] = in.readInt();
                yield new NbtIntArray(arr);
            }
            case TAG_LONG_ARRAY -> {
                int len = in.readInt();
                long[] arr = new long[len];
                for (int i = 0; i < len; i++) arr[i] = in.readLong();
                yield new NbtLongArray(arr);
            }
            default -> throw new IOException("Unknown NBT tag type: " + type);
        };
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
        if (val instanceof Byte b) return b + "b";
        if (val instanceof Short s) return s + "s";
        if (val instanceof Integer i) return String.valueOf(i);
        if (val instanceof Long l) return l + "L";
        if (val instanceof Float f) return f + "f";
        if (val instanceof Double d) return d + "d";
        if (val instanceof String str) return quoteSnbtString(str);
        if (val instanceof NbtByteArray ba) {
            StringBuilder sb = new StringBuilder("[B;");
            for (int i = 0; i < ba.data.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(ba.data[i]).append('b');
            }
            return sb.append(']').toString();
        }
        if (val instanceof NbtIntArray ia) {
            StringBuilder sb = new StringBuilder("[I;");
            for (int i = 0; i < ia.data.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(ia.data[i]);
            }
            return sb.append(']').toString();
        }
        if (val instanceof NbtLongArray la) {
            StringBuilder sb = new StringBuilder("[L;");
            for (int i = 0; i < la.data.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(la.data[i]).append('L');
            }
            return sb.append(']').toString();
        }
        if (val instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(toSnbt(list.get(i)));
            }
            return sb.append(']').toString();
        }
        if (val instanceof Map<?, ?> map) {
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
        return obj instanceof Number n ? n.intValue() : fallback;
    }

    private record NbtByteArray(byte[] data) {}
    private record NbtIntArray(int[] data) {}
    private record NbtLongArray(long[] data) {}
}
