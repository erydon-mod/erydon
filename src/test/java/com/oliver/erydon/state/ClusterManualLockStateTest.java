package com.oliver.erydon.state;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClusterManualLockStateTest {
    @Test
    void publishedPositionDataIsIndexedWithoutChangingItsSaveFormat() {
        BlockPos column = new BlockPos(-17, 80, 15);
        BlockPos wall = new BlockPos(-16, 48, 16);
        NbtCompound locks = new NbtCompound();
        locks.putLongArray("column", new long[]{column.asLong()});
        NbtCompound spacing = new NbtCompound();
        spacing.putLongArray("positions", new long[]{wall.asLong()});
        spacing.putIntArray("values", new int[]{5});
        NbtCompound numbers = new NbtCompound();
        numbers.put("georgian_wall_corner_spacing", spacing);
        NbtCompound saved = new NbtCompound();
        saved.put("locks", locks);
        saved.put("int_values", numbers);

        ClusterManualLockState loaded = ClusterManualLockState.fromNbt(saved);
        assertTrue(loaded.authoredInChunk(ChunkPos.toLong(-2, 0)).contains(column.asLong()));
        assertTrue(loaded.authoredInChunk(ChunkPos.toLong(-1, 1)).contains(wall.asLong()));
        assertTrue(loaded.authoredInChunk(ChunkPos.toLong(-1, 0)).isEmpty());
        assertTrue(loaded.changedByChunk().isEmpty());
        assertTrue(loaded.isLocked("column", column));
        assertEquals(5, loaded.getIntInternal("georgian_wall_corner_spacing", wall));
        assertEquals(saved, loaded.writeNbt(new NbtCompound()));
    }
}
