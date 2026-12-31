package com.oliver.erydon.block.entity;

import com.oliver.erydon.block.ArchLayerBlock;
import com.oliver.erydon.block.ArchLayerBlock.Cell;
import net.fabricmc.fabric.api.rendering.data.v1.RenderAttachmentBlockEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.util.math.BlockPos;

/**
 * Four local cell coordinates avoid multiplying every full arch arrangement by
 * eight depths. Only structural edits write them. No ticker or entity renderer.
 */
public final class ArchLayerBlockEntity extends BlockEntity implements RenderAttachmentBlockEntity {
    private volatile Cell cell;
    private volatile Snapshot snapshot;
    private record Snapshot(Cell cell, BlockState owner, BlockState model) {}

    public ArchLayerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.archLayer(), pos, state);
    }

    public boolean assigned() { return cell != null; }

    public void setCell(Cell next) {
        if (next.equals(cell)) return;
        cell = next;
        markDirty();
        if (world != null) world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_LISTENERS);
    }

    public BlockState sourceState(BlockState state) {
        var current = cell;
        var cached = snapshot;
        if (cached != null && current == cached.cell && state == cached.owner) return cached.model;
        var model = ((ArchLayerBlock) state.getBlock()).sourceState(state, current == null ? Cell.SINGLE : current);
        snapshot = new Snapshot(current, state, model);
        return model;
    }

    @Override public Object getRenderAttachmentData() { return sourceState(getCachedState()); }

    @Override protected void writeNbt(NbtCompound nbt) {
        super.writeNbt(nbt);
        var current = cell;
        if (current != null) nbt.putIntArray("Cell", new int[]{current.width(), current.height(), current.x(), current.row()});
    }

    @Override public void readNbt(NbtCompound nbt) {
        super.readNbt(nbt);
        int[] data = nbt.getIntArray("Cell");
        Cell saved = data.length == 4 ? new Cell(data[0], data[1], data[2], data[3]) : null;
        cell = saved != null && saved.valid() ? saved : null;
        if (world != null && world.isClient) {
            world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_LISTENERS);
        }
    }

    @Override public BlockEntityUpdateS2CPacket toUpdatePacket() { return BlockEntityUpdateS2CPacket.create(this); }
    @Override public NbtCompound toInitialChunkDataNbt() { return createNbt(); }
}
