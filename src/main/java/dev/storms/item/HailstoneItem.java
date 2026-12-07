package dev.storms.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A hailstone. Left lying on the ground it melts within a minute, so pick it up quickly. */
public class HailstoneItem extends Item {
    /** Ticks a hailstone lies on the ground before it melts. */
    public static final int MELT_TICKS = 1200;

    public HailstoneItem(Properties properties) {
        super(properties);
    }

    @Override
    public int getEntityLifespan(ItemStack stack, Level level) {
        return MELT_TICKS;
    }
}
