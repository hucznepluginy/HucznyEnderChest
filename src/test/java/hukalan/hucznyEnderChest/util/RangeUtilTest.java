package hukalan.hucznyEnderChest.util;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RangeUtilTest {

    @Test
    public void parsesSingleSlot() {
        assertEquals(List.of(7), RangeUtil.parseRange("7"));
    }

    @Test
    public void parsesInclusiveRange() {
        assertEquals(Arrays.asList(1, 2, 3), RangeUtil.parseRange("1;3"));
    }

    @Test
    public void normalisesReversedRange() {
        assertEquals(Arrays.asList(1, 2, 3), RangeUtil.parseRange("3;1"));
    }

    @Test
    public void trimsWhitespace() {
        assertEquals(Arrays.asList(2, 3, 4), RangeUtil.parseRange(" 2 ; 4 "));
    }

    @Test
    public void returnsEmptyForNull() {
        assertEquals(Collections.emptyList(), RangeUtil.parseRange(null));
    }

    @Test
    public void returnsEmptyForGarbage() {
        assertTrue(RangeUtil.parseRange("not-a-slot").isEmpty());
    }

    @Test
    public void returnsEmptyForMalformedRange() {
        assertTrue(RangeUtil.parseRange("1;2;3").isEmpty());
    }
}
