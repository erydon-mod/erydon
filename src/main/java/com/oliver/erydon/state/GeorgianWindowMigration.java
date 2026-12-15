package com.oliver.erydon.state;

import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.Piece;
import com.oliver.erydon.migration.ErydonIdMigration;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.chunk.ProtoChunk;

import java.util.function.Function;

/** Recover only manually authored rows from pre-compact 1.20.1 chunk palettes. */
public final class GeorgianWindowMigration {
    private static final Piece[] PIECES = Piece.values();

    private GeorgianWindowMigration() {}

    public static void capture(ServerWorld world, ChunkPos pos, NbtCompound nbt, ProtoChunk chunk) {
        // Vanilla decodes on the server executor. Keep persistent-state access
        // confined to it even when a mod has moved decoding to a worker.
        if (!world.getServer().isOnThread()) {
            world.getServer().execute(() -> capture(world, pos, nbt, chunk));
            return;
        }
        ClusterManualLockState locks = ClusterManualLockState.get(world);
        if (!locks.hasGeorgianLocks()) return;
        capture(locks, pos, nbt, chunk::getBlockState);
    }

    public static void capture(ClusterManualLockState locks, ChunkPos pos, NbtCompound nbt,
                               Function<BlockPos, BlockState> decoded) {
        var positions = locks.authoredInChunk(pos.toLong());
        if (positions.isEmpty()) return;
        NbtList sections = nbt.getList("sections", NbtElement.COMPOUND_TYPE);
        var entries = positions.iterator();
        while (entries.hasNext()) {
            BlockPos at = BlockPos.fromLong(entries.nextLong());
            // Already migrated rows are authoritative, including after a partial save.
            if (locks.georgianLayout(at) != 17) continue;
            BlockState state = decoded.apply(at);
            if (!(state.getBlock() instanceof WindowFrenchGeorgianBlock)) continue;
            for (int i = 0; i < sections.size(); i++) {
                NbtCompound section = sections.getCompound(i);
                if (!section.contains("Y", NbtElement.NUMBER_TYPE) || section.getByte("Y") != (at.getY() >> 4)) continue;
                int value = read(section.getCompound("block_states"), at, state);
                if (value != 0) locks.rememberGeorgianLayout(at, value);
                break;
            }
        }
    }

    private static int read(NbtCompound states, BlockPos pos, BlockState decoded) {
        NbtList palette = states.getList("palette", NbtElement.COMPOUND_TYPE);
        int count = palette.size();
        if (count < 1 || count > 4096) return 0;
        int index = 0;
        if (count > 1) {
            // 1.20.1 packs X fastest, then Z, then Y. Each long is padded
            // independently, even for the local palette of a global container.
            int bits = Math.max(4, MathHelper.ceilLog2(count));
            int perWord = 64 / bits;
            long[] words = states.getLongArray("data");
            if (words.length != (4096 + perWord - 1) / perWord) return 0;
            int cell = (pos.getY() & 15) << 8 | (pos.getZ() & 15) << 4 | (pos.getX() & 15);
            index = (int) (words[cell / perWord] >>> (cell % perWord * bits)) & ((1 << bits) - 1);
            if (index >= count) return 0;
        }
        NbtCompound entry = palette.getCompound(index);
        NbtCompound properties = entry.getCompound("Properties");
        String piece = properties.getString("piece");
        String sill = properties.getString("sill");
        if (piece.isEmpty() || !("true".equals(sill) || "false".equals(sill))) return 0;
        Identifier old = Identifier.tryParse(entry.getString("Name"));
        Identifier actual = Registries.BLOCK.getId(decoded.getBlock());
        if (old == null || !actual.getNamespace().equals(old.getNamespace())
                || !actual.getPath().equals(ErydonIdMigration.canonicalPath(old.getPath()))) return 0;
        for (Piece value : PIECES) {
            if (value.asString().equals(piece)) {
                return WindowFrenchGeorgianBlock.layout(value, "true".equals(sill)).code();
            }
        }
        return 0;
    }
}
