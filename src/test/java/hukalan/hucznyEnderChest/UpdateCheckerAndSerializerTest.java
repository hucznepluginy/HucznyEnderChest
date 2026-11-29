package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.update.UpdateChecker;
import hukalan.hucznyEnderChest.util.ItemStackSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class UpdateCheckerAndSerializerTest {

    @Before
    public void setUp() {
        BukkitTestHarness.ensureInstalled();
    }

    @Test
    public void parsesModrinthJsonSafely() {
        String json = "[{\"id\":\"abc\",\"version_number\":\"1.2.1\",\"name\":\"Hotfix\"},{\"version_number\":\"1.1\"}]";
        assertEquals("1.2.1", UpdateChecker.parseLatestVersion(json));
        assertNull(UpdateChecker.parseLatestVersion("[]"));
        assertNull(UpdateChecker.parseLatestVersion("not-json"));
        assertNull(UpdateChecker.parseLatestVersion(null));
    }

    @Test
    public void comparesSemanticVersionsCorrectly() {
        assertTrue(UpdateChecker.isNewer("1.2.1", "1.2"));
        assertTrue(UpdateChecker.isNewer("1.3", "1.2.1"));
        assertTrue(UpdateChecker.isNewer("1.10", "1.2"));
        assertFalse(UpdateChecker.isNewer("1.2", "1.2.1"));
        assertFalse(UpdateChecker.isNewer("1.2.1", "1.2.1"));
        assertFalse(UpdateChecker.isNewer("1.1", "1.2"));
    }

    @Test
    public void serializesAndDeserializesItemStacks() {
        ItemStack[] input = new ItemStack[54];
        input[0] = new ItemStack(Material.DIAMOND, 32);
        input[5] = new ItemStack(Material.ENDER_PEARL, 16);
        input[10] = null;
        input[53] = new ItemStack(Material.AIR);

        String encoded = ItemStackSerializer.serialize(input);
        assertTrue(encoded.startsWith("bukkit:"));

        ItemStack[] decoded = ItemStackSerializer.deserialize(encoded, 54);
        assertEquals(54, decoded.length);
        assertEquals(Material.DIAMOND, decoded[0].getType());
        assertEquals(32, decoded[0].getAmount());
        assertEquals(Material.ENDER_PEARL, decoded[5].getType());
        assertEquals(16, decoded[5].getAmount());
        assertEquals(Material.AIR, decoded[10].getType());
        assertEquals(Material.AIR, decoded[53].getType());
    }

    @Test
    public void handlesEmptyAndInvalidSerializedDataGracefully() {
        ItemStack[] empty = ItemStackSerializer.deserialize("", 27);
        assertEquals(27, empty.length);
        for (ItemStack item : empty) {
            assertEquals(Material.AIR, item.getType());
        }

        ItemStack[] legacyDeadPrefix = ItemStackSerializer.deserialize("nbtbytes:abc", 27);
        assertEquals(27, legacyDeadPrefix.length);
    }
}
