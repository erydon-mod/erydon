package com.oliver.erydon.network;

import com.oliver.erydon.state.AuthoredBlockSettings;
import com.oliver.erydon.state.ClusterManualLockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.Collection;
import java.util.List;

public final class AuthoredSettingsNetworking {
    public static final Identifier UPDATE = new Identifier("erydon", "authored_block_settings");
    public static final int MAX_ENTRIES = 4096;

    private AuthoredSettingsNetworking() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            var changes = ClusterManualLockState.get(world).changedByChunk();
            for (Long2ObjectMap.Entry<LongSet> entry : changes.long2ObjectEntrySet()) {
                send(world, entry.getValue(), PlayerLookup.tracking(world, new ChunkPos(entry.getLongKey())));
            }
            changes.clear();
        });
    }

    public static void onChunkSent(ServerPlayerEntity player, ChunkPos chunk) {
        ServerWorld world = player.getServerWorld();
        send(world, ClusterManualLockState.get(world).authoredInChunk(chunk.toLong()), List.of(player));
    }

    private static void send(ServerWorld world, LongSet positions, Collection<ServerPlayerEntity> players) {
        if (positions.isEmpty() || players.isEmpty()) return;
        List<ServerPlayerEntity> receivers = players.stream()
                .filter(player -> ServerPlayNetworking.canSend(player, UPDATE)).toList();
        if (receivers.isEmpty()) return;
        LongIterator it = positions.iterator();
        int remaining = positions.size();
        while (remaining > 0) {
            int count = Math.min(MAX_ENTRIES, remaining);
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeIdentifier(world.getRegistryKey().getValue());
            buf.writeVarInt(count);
            for (int i = 0; i < count; i++) {
                long pos = it.nextLong();
                buf.writeLong(pos);
                buf.writeShort(AuthoredBlockSettings.packed(world, BlockPos.fromLong(pos)));
            }
            receivers.forEach(player -> ServerPlayNetworking.send(player, UPDATE, buf));
            remaining -= count;
        }
    }
}
