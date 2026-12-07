package dev.storms.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A twisted log: what a tornado leaves of a log it wrenched but couldn't tear away. It lies along
 * an axis like any log and burns like one.
 */
public class TwistedLogBlock extends RotatedPillarBlock {
    public static final MapCodec<TwistedLogBlock> CODEC = simpleCodec(TwistedLogBlock::new);

    public TwistedLogBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends TwistedLogBlock> codec() {
        return CODEC;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 5;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 5;
    }
}
