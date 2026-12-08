package dev.storms.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A hailstone. Left lying on the ground it melts in a few minutes, so pick it up before then. */
public class HailstoneItem extends Item {
    /** Ticks a hailstone lies on the ground before it melts. */
    public static final int MELT_TICKS = 3600;

    public HailstoneItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getEntityLifespan(ItemStack stack, Level level) {
        return MELT_TICKS;
    }
}
