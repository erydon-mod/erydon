package com.oliver.erydon.client;

import com.oliver.erydon.network.AuthoredSettingsNetworking;
import com.oliver.erydon.state.AuthoredBlockSettings;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.Map;
import java.util.WeakHashMap;

public final class AuthoredSettingsNetworkingClient {
    private static final Map<ClientWorld, Long2ObjectOpenHashMap<Long2IntOpenHashMap>> WORLDS = new WeakHashMap<>();

    // ClientWorld is unavailable in Indigo/Sodium rebuild snapshots. Publish only
    // the active world's manual layouts, with immutable copies of changed chunks.
    private record Windows(WeakReference<ClientWorld> world, Long2ObjectOpenHashMap<Long2IntOpenHashMap> chunks) {}
    private static volatile Windows windows;

    private AuthoredSettingsNetworkingClient() {}

    private static void publish(ClientWorld world, long chunk, Long2IntOpenHashMap entries) {
        Windows previous = windows;
        var next = previous != null && previous.world().get() == world
                ? previous.chunks().clone() : new Long2ObjectOpenHashMap<Long2IntOpenHashMap>();
        if (entries == null || entries.isEmpty()) next.remove(chunk);
        else next.put(chunk, entries);
        windows = next.isEmpty() ? null : new Windows(new WeakReference<>(world), next);
    }

    public static void register() {
        AuthoredBlockSettings.setWindowLookup((view, pos) -> {
            Windows snapshot = windows;
            if (snapshot == null) return 0;
            ClientWorld current = snapshot.world().get();
            if (current == null || current != MinecraftClient.getInstance().world
                    || view instanceof World && view != current) return 0;
            var overrides = snapshot.chunks().get(ChunkPos.toLong(pos));
            return overrides == null ? 0 : overrides.get(pos.asLong());
        });
        AuthoredBlockSettings.setClientLookup((world, pos) -> {
            var chunks = WORLDS.get(world);
            var values = chunks == null ? null : chunks.get(ChunkPos.toLong(pos));
            return values == null ? 0 : values.get(pos.asLong());
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            var chunks = WORLDS.get(world);
            long key = chunk.getPos().toLong();
            if (chunks != null) chunks.remove(key);
            Windows snapshot = windows;
            if (snapshot != null && snapshot.world().get() == world && snapshot.chunks().containsKey(key))
                publish(world, key, null);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            WORLDS.clear();
            windows = null;
        });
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
                // The server sends one chunk per packet.
                Long2IntOpenHashMap updates = null;
                long chunk = 0;
                for (int i = 0; i < count; i++) {
                    chunk = ChunkPos.toLong(BlockPos.unpackLongX(positions[i]) >> 4, BlockPos.unpackLongZ(positions[i]) >> 4);
                    var old = chunks.get(chunk);
                    int before = old == null ? 0 : AuthoredBlockSettings.windowLayout(old.get(positions[i]));
                    int after = AuthoredBlockSettings.windowLayout(values[i]);
                    if (before != after) {
                        if (updates == null) {
                            Windows snapshot = windows;
                            var existing = snapshot != null && snapshot.world().get() == world
                                    ? snapshot.chunks().get(chunk) : null;
                            updates = existing == null ? new Long2IntOpenHashMap() : existing.clone();
                        }
                        if (after == 0) updates.remove(positions[i]);
                        else updates.put(positions[i], after);
                    }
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
                if (updates != null) {
                    publish(world, chunk, updates);
                    for (long position : positions) {
                        int x = BlockPos.unpackLongX(position), y = BlockPos.unpackLongY(position);
                        int z = BlockPos.unpackLongZ(position);
                        client.worldRenderer.scheduleBlockRenders(x - 1, y - 1, z - 1, x + 1, y + 1, z + 1);
                    }
                }
            });
        });
    }
}
