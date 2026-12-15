package com.oliver.erydon.mixin;

import com.oliver.erydon.state.GeorgianWindowMigration;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
abstract class GeorgianWindowChunkMixin {
    // The decoded chunk identifies the actual block. The original section NBT
    // still distinguishes old palette entries collapsed by the compact codec.
    @Inject(method = "deserialize", at = @At("RETURN"), require = 1)
    private static void erydon$restoreLockedWindows(ServerWorld world, PointOfInterestStorage poi,
                                                    ChunkPos pos, NbtCompound nbt,
                                                    CallbackInfoReturnable<ProtoChunk> result) {
        GeorgianWindowMigration.capture(world, pos, nbt, result.getReturnValue());
    }
}
