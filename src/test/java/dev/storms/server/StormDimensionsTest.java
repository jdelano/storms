package dev.storms.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class StormDimensionsTest {
    @Test
    void byDefaultOnlyTheOverworld() {
        List<String> list = List.of("minecraft:overworld");
        assertTrue(StormDimensions.matches(list, "minecraft:overworld", true));
        assertFalse(StormDimensions.matches(list, "minecraft:the_nether", false));
        assertFalse(StormDimensions.matches(list, "minecraft:the_end", false));
        assertFalse(StormDimensions.matches(list, "somemod:skylands", true));
    }

    @Test
    void wildcardsTakeInOnlyDimensionsUnderAnOpenSky() {
        List<String> all = List.of("*");
        assertTrue(StormDimensions.matches(all, "minecraft:overworld", true));
        assertTrue(StormDimensions.matches(all, "somemod:skylands", true));
        assertFalse(StormDimensions.matches(all, "minecraft:the_nether", false));
        List<String> mod = List.of("minecraft:overworld", "somemod:*");
        assertTrue(StormDimensions.matches(mod, "somemod:skylands", true));
        assertFalse(StormDimensions.matches(mod, "somemod:caverns", false));
        assertFalse(StormDimensions.matches(mod, "othermod:skylands", true));
    }

    @Test
    void aDimensionNamedInFullAlwaysCounts() {
        assertTrue(StormDimensions.matches(List.of("minecraft:the_nether"), "minecraft:the_nether", false));
    }

    @Test
    void anEmptyListMeansNowhere() {
        assertFalse(StormDimensions.matches(List.of(), "minecraft:overworld", true));
    }

    @Test
    void onlyProperEntriesAreAccepted() {
        assertTrue(StormDimensions.valid("minecraft:overworld"));
        assertTrue(StormDimensions.valid("some_mod:deep/dark.place"));
        assertTrue(StormDimensions.valid("somemod:*"));
        assertTrue(StormDimensions.valid("*"));
        assertFalse(StormDimensions.valid("overworld"));
        assertFalse(StormDimensions.valid("Minecraft:Overworld"));
        assertFalse(StormDimensions.valid("*:overworld"));
        assertFalse(StormDimensions.valid(""));
        assertFalse(StormDimensions.valid(42));
    }

    @Test
    void frequencyEntriesNeedAPatternAndAMultiplierUpTo100() {
        assertTrue(StormDimensions.validFrequency("minecraft:overworld 1"));
        assertTrue(StormDimensions.validFrequency("somemod:skylands 0"));
        assertTrue(StormDimensions.validFrequency("somemod:* 3"));
        assertTrue(StormDimensions.validFrequency("* 0.5"));
        assertTrue(StormDimensions.validFrequency("some_mod:deep/dark.place 100"));
        assertTrue(StormDimensions.validFrequency("somemod:skylands  2.5"));
        assertFalse(StormDimensions.validFrequency("somemod:skylands"));
        assertFalse(StormDimensions.validFrequency("somemod:skylands 101"));
        assertFalse(StormDimensions.validFrequency("somemod:skylands -1"));
        assertFalse(StormDimensions.validFrequency("somemod:skylands NaN"));
        assertFalse(StormDimensions.validFrequency("somemod:skylands 1e2"));
        assertFalse(StormDimensions.validFrequency("somemod:skylands 2 3"));
        assertFalse(StormDimensions.validFrequency("skylands 2"));
        assertFalse(StormDimensions.validFrequency("SomeMod:Skylands 2"));
        assertFalse(StormDimensions.validFrequency("*:skylands 2"));
        assertFalse(StormDimensions.validFrequency("3"));
        assertFalse(StormDimensions.validFrequency(""));
        assertFalse(StormDimensions.validFrequency(3));
    }

    @Test
    void theFirstMatchingEntryDecides() {
        List<String> entries = List.of("somemod:fold 0", "somemod:* 3", "* 0.5", "somemod:halcyon 7");
        assertEquals(0.0, StormDimensions.frequency(entries, "somemod:fold", true));
        assertEquals(3.0, StormDimensions.frequency(entries, "somemod:halcyon", true));
        assertEquals(0.5, StormDimensions.frequency(entries, "minecraft:overworld", true));
    }

    @Test
    void frequencyWildcardsTakeInOnlyDimensionsUnderAnOpenSky() {
        List<String> entries = List.of("somemod:* 3", "* 0");
        assertEquals(3.0, StormDimensions.frequency(entries, "somemod:skylands", true));
        assertEquals(1.0, StormDimensions.frequency(entries, "somemod:caverns", false));
        assertEquals(1.0, StormDimensions.frequency(entries, "minecraft:the_nether", false));
        assertEquals(0.0, StormDimensions.frequency(entries, "minecraft:overworld", true));
        // Named in full, it counts whatever its sky.
        assertEquals(4.0, StormDimensions.frequency(List.of("somemod:caverns 4"), "somemod:caverns", false));
    }

    @Test
    void aDimensionNoEntryMatchesGetsOne() {
        assertEquals(1.0, StormDimensions.frequency(List.of(), "minecraft:overworld", true));
        assertEquals(1.0, StormDimensions.frequency(List.of("somemod:fold 0"), "minecraft:overworld", true));
        // Malformed entries are passed over.
        assertEquals(1.0, StormDimensions.frequency(List.of("minecraft:overworld", "minecraft:overworld 500"), "minecraft:overworld", true));
    }
}
