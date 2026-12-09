package dev.storms.server;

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
}
