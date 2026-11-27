package com.oliver.erydon.client;

import com.oliver.erydon.block.CorniceAssembly;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.jetbrains.annotations.Nullable;

public final class ErydonBlockPick {
    private ErydonBlockPick() { }

    public static ItemStack pick(BlockView world, BlockPos pos, BlockState state, boolean copy) {
        if (state.getBlock() instanceof CorniceAssemblyBlock) {
            var player = MinecraftClient.getInstance().player;
            if (player == null) return ItemStack.EMPTY;
            Vec3d start = player.getEyePos();
            state = cornicePart(world, pos, start, player.getRotationVec(1));
            if (state == null) return ItemStack.EMPTY;
        }
        return PickedBlockProperties.stackFor(world, pos, state, copy);
    }

    public static @Nullable BlockState cornicePart(BlockView world, BlockPos pos, Vec3d start, Vec3d direction) {
        double reach = start.distanceTo(Vec3d.ofCenter(pos)) + 2;
        int index = CorniceAssembly.partIndexAt(world, pos, start, start.add(direction.normalize().multiply(reach)));
        return index < 0 ? null : CorniceAssembly.contents(world, pos).parts().get(index);
    }
}
