package com.oliver.erydon.mixin;

import com.oliver.erydon.network.AuthoredSettingsNetworking;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.world.chunk.WorldChunk;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThreadedAnvilChunkStorage.class)
abstract class AuthoredSettingsChunkWatchMixin {
    @Inject(method = "sendChunkDataPackets", at = @At("TAIL"))
    private void erydon$sendAuthoredSettings(ServerPlayerEntity player, MutableObject<ChunkDataS2CPacket> packet,
                                              WorldChunk chunk, CallbackInfo ci) {
        AuthoredSettingsNetworking.onChunkSent(player, chunk.getPos());
    }
}
