package dev.storms.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Twisted timber and twisted planks: wood that catches fire as easily as planks. */
public class TwistedWoodBlock extends Block {
    public static final MapCodec<TwistedWoodBlock> CODEC = simpleCodec(TwistedWoodBlock::new);

    public TwistedWoodBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends TwistedWoodBlock> codec() {
        return CODEC;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 20;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 5;
    }
}
