package com.oliver.erydon.mixin.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.compat.axiom.AxiomAuthoredSettings;
import com.oliver.erydon.state.AuthoredBlockSettings;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.packets.AxiomServerboundRequestChunkData$RequestChunkDataChunkProcessHandler")
abstract class RequestAuthoredSettingsChunkMixin {
    @Unique
    private NbtCompound erydon$authoredTag;

    @Shadow(remap = false)
    private void sendBlockEntity(ServerPlayerEntity player, long now, BlockEntity entity) {
        throw new AssertionError();
    }

    // Axiom reaches this section scan only after approving the NBT request.
    @WrapOperation(method = "processChunk", remap = false,
            at = @At(value = "INVOKE", remap = true, target = "Lnet/minecraft/world/chunk/ChunkSection;hasAny(Ljava/util/function/Predicate;)Z"))
    private boolean erydon$scanSectionsWithAuthoredControls(ChunkSection section, Predicate<BlockState> hasData,
                                                          Operation<Boolean> original) {
        return original.call(section, hasData.or(state -> AuthoredBlockSettings.supports(state.getBlock())));
    }

    @WrapOperation(method = "processChunk", remap = false,
            at = @At(value = "INVOKE", remap = true, target = "Lnet/minecraft/block/BlockState;hasBlockEntity()Z"))
    private boolean erydon$visitAuthoredControls(BlockState state, Operation<Boolean> original) {
        return original.call(state) || AuthoredBlockSettings.supports(state.getBlock());
    }

    // Both the requested positions and the section scan use this loaded chunk lookup.
    @WrapOperation(method = "processChunk", remap = false, require = 2,
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/world/chunk/WorldChunk;getBlockEntity(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/chunk/WorldChunk$CreationType;)Lnet/minecraft/block/entity/BlockEntity;"))
    private BlockEntity erydon$sendAuthoredControls(WorldChunk chunk, BlockPos pos, WorldChunk.CreationType creation,
                                                    Operation<BlockEntity> original,
                                                    @Local(argsOnly = true) ServerPlayerEntity player,
                                                    @Local(argsOnly = true) long now) {
        BlockEntity entity = original.call(chunk, pos, creation);
        if (entity != null || !(chunk.getWorld() instanceof ServerWorld world)) return entity;

        NbtCompound tag = AxiomAuthoredSettings.envelope(world, pos, chunk.getBlockState(pos));
        if (tag != null) {
            erydon$authoredTag = tag;
            try {
                sendBlockEntity(player, now, null);
            } finally {
                erydon$authoredTag = null;
            }
        }
        return null;
    }

    @WrapOperation(method = "sendBlockEntity", remap = false,
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/block/entity/BlockEntity;createNbt()Lnet/minecraft/nbt/NbtCompound;"))
    private NbtCompound erydon$writeAuthoredControls(BlockEntity entity, Operation<NbtCompound> original) {
        return entity == null && erydon$authoredTag != null ? erydon$authoredTag : original.call(entity);
    }
}
