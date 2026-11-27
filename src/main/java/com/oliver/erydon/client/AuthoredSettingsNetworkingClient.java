package com.oliver.erydon.client;

import com.oliver.erydon.network.AuthoredSettingsNetworking;
import com.oliver.erydon.state.AuthoredBlockSettings;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.Map;
import java.util.WeakHashMap;

public final class AuthoredSettingsNetworkingClient {
    private static final Map<ClientWorld, Long2ObjectOpenHashMap<Long2IntOpenHashMap>> WORLDS = new WeakHashMap<>();

    private AuthoredSettingsNetworkingClient() {}

    public static void register() {
        AuthoredBlockSettings.setClientLookup((world, pos) -> {
            var chunks = WORLDS.get(world);
            var values = chunks == null ? null : chunks.get(ChunkPos.toLong(pos));
            return values == null ? 0 : values.get(pos.asLong());
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            var chunks = WORLDS.get(world);
            if (chunks != null) chunks.remove(chunk.getPos().toLong());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> WORLDS.clear());
        ClientPlayNetworking.registerGlobalReceiver(AuthoredSettingsNetworking.UPDATE, (client, handler, buf, response) -> {
            var dimension = buf.readIdentifier();
            int count = buf.readVarInt();
            if (count < 0 || count > AuthoredSettingsNetworking.MAX_ENTRIES) return;
            long[] positions = new long[count];
            int[] values = new int[count];
            for (int i = 0; i < count; i++) {
                positions[i] = buf.readLong();
                values[i] = buf.readUnsignedShort();
            }
            client.execute(() -> {
                var world = client.world;
                if (world == null || !dimension.equals(world.getRegistryKey().getValue()) || handler != client.getNetworkHandler()) return;
                var chunks = WORLDS.computeIfAbsent(world, ignored -> new Long2ObjectOpenHashMap<>());
                for (int i = 0; i < count; i++) {
                    long chunk = ChunkPos.toLong(BlockPos.unpackLongX(positions[i]) >> 4, BlockPos.unpackLongZ(positions[i]) >> 4);
                    if (values[i] != 0) {
                        chunks.computeIfAbsent(chunk, ignored -> new Long2IntOpenHashMap()).put(positions[i], values[i]);
                    } else {
                        var entries = chunks.get(chunk);
                        if (entries != null) {
                            entries.remove(positions[i]);
                            if (entries.isEmpty()) chunks.remove(chunk);
                        }
                    }
                }
            });
        });
    }
}
