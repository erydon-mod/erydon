package com.oliver.erydon.mixin.client.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.client.ErydonBlockPick;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.editor.EditorUI", remap = false)
abstract class EditorBlockPickMixin {
    @Shadow public static Vec3d getMouseLookVector() { throw new AssertionError(); }

    // The first state read in each path is the clicked block. A second read in
    // drawOverlayInternal belongs to dragging a full palette state into a tool.
    @WrapOperation(method = {"handleBasicInputs", "drawOverlayInternal"}, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/world/ClientWorld;getBlockState(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;", remap = true))
    private static BlockState erydon$plainEditorPick(ClientWorld world, BlockPos pos, Operation<BlockState> original) {
        BlockState state = original.call(world, pos);
        if (!PickedBlockProperties.owns(state)) return state;
        if (state.getBlock() instanceof CorniceAssemblyBlock) {
            Vec3d camera = MinecraftClient.getInstance().gameRenderer.getCamera().getPos();
            BlockState part = ErydonBlockPick.cornicePart(world, pos, camera, getMouseLookVector());
            if (part == null) return state;
            state = part;
        }
        return state.getBlock().getDefaultState();
    }
}
