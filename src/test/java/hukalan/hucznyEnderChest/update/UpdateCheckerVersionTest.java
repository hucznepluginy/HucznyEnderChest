package hukalan.hucznyEnderChest.update;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UpdateCheckerVersionTest {

    @Test
    public void detectsNewerPatchVersion() {
        assertTrue(UpdateChecker.isNewer("1.4.1", "1.4"));
    }

    @Test
    public void detectsNewerMinorVersion() {
        assertTrue(UpdateChecker.isNewer("1.5", "1.4"));
    }

    @Test
    public void comparesNumbersNumericallyNotLexically() {
        assertTrue(UpdateChecker.isNewer("1.10", "1.9"));
        assertFalse(UpdateChecker.isNewer("1.9", "1.10"));
    }

    @Test
    public void equalVersionsAreNotNewer() {
        assertFalse(UpdateChecker.isNewer("1.4", "1.4"));
        assertFalse(UpdateChecker.isNewer("1.4.0", "1.4"));
    }

    @Test
    public void olderVersionIsNotNewer() {
        assertFalse(UpdateChecker.isNewer("1.3", "1.4"));
    }
}
