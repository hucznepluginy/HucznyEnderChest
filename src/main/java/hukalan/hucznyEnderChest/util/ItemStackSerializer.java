package hukalan.hucznyEnderChest.util;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

public class ItemStackSerializer {

    public static String serialize(ItemStack[] items) {
        if (items == null) return "";
        try {
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            BukkitObjectOutputStream dataOutput = new BukkitObjectOutputStream(outputStream);
            dataOutput.writeInt(items.length);

            for (ItemStack item : items) {
                dataOutput.writeObject(item);
            }

            dataOutput.close();
            return "bukkit:" + Base64.getEncoder().encodeToString(outputStream.toByteArray());
        } catch (Exception e) {
            e.printStackTrace();
            return "";
        }
    }

    public static ItemStack[] deserialize(String str, int defaultSize) {
        if (defaultSize <= 0) defaultSize = 54;
        if (str == null || str.isEmpty()) {
            return createEmptyArray(defaultSize);
        }

        if (str.startsWith("bukkit:")) {
            return deserializeBukkit(str.substring(7), defaultSize);
        }

        if (str.startsWith("nbtbytes:")) {
            return createEmptyArray(defaultSize);
        }

        return createEmptyArray(defaultSize);
    }

    private static ItemStack[] deserializeBukkit(String base64Data, int defaultSize) {
        try {
            ByteArrayInputStream inputStream = new ByteArrayInputStream(
                    Base64.getDecoder().decode(base64Data.replaceAll("\\s+", ""))
            );
            BukkitObjectInputStream dataInput = new BukkitObjectInputStream(inputStream);
            int size = dataInput.readInt();
            int allocSize = Math.max(size, defaultSize);
            ItemStack[] items = new ItemStack[allocSize];

            for (int i = 0; i < size; i++) {
                items[i] = (ItemStack) dataInput.readObject();
                if (items[i] == null) {
                    items[i] = new ItemStack(Material.AIR);
                }
            }
            for (int i = size; i < allocSize; i++) {
                items[i] = new ItemStack(Material.AIR);
            }

            dataInput.close();
            return items;
        } catch (Exception e) {
            e.printStackTrace();
            return createEmptyArray(defaultSize);
        }
    }

    public static ItemStack[] deserialize(String str) {
        return deserialize(str, 54);
    }

    private static ItemStack[] createEmptyArray(int size) {
        ItemStack[] empty = new ItemStack[size];
        for (int i = 0; i < size; i++) {
            empty[i] = new ItemStack(Material.AIR);
        }
        return empty;
    }
}
