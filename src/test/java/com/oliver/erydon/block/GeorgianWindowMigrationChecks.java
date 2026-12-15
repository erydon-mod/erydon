package com.oliver.erydon.block;

import com.oliver.erydon.block.WindowFrenchGeorgianBlock.Piece;
import com.oliver.erydon.state.ClusterManualLockState;
import com.oliver.erydon.state.GeorgianWindowMigration;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.collection.IdList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.PalettedContainer;

import java.util.ArrayList;
import java.util.List;

import static com.oliver.erydon.state.ClusterManualLockState.WINDOW_FRENCH_GEORGIAN_SCOPE;

/** Exercise the 1.20.1 block-state section codec, including padded local and global palettes. */
public final class GeorgianWindowMigrationChecks {
    private static final Identifier CANONICAL = new Identifier("erydon", "glacium_aged_window_french_georgian");
    private static final Identifier LEGACY = new Identifier("erydon", "glacium_window_french_georgian_aged");
    private static final ChunkPos CHUNK = new ChunkPos(-2, 3);

    private GeorgianWindowMigrationChecks() {}

    public static void run() throws Exception {
        // Resolve the real mixin target before running the palette fixtures.
        net.minecraft.world.ChunkSerializer.class.getDeclaredMethods();
        if (!Registries.BLOCK.containsId(CANONICAL)) {
            Registry.register(Registries.BLOCK, CANONICAL,
                    new WindowFrenchGeorgianBlock(AbstractBlock.Settings.create().nonOpaque().dynamicBounds()));
        }
        if (!Registries.BLOCK.containsId(LEGACY)) Registries.BLOCK.addAlias(LEGACY, CANONICAL);
        var states = Registries.BLOCK.get(CANONICAL).getStateManager().getStates();
        require(states.size() == 288, "French window compact state count changed");
        for (int count : new int[]{1, 2, 17, 257}) checkSection(states, count);
        System.out.println("ERYDON_GEORGIAN_LOCK_MIGRATION_OK palettes=1,2,17,257 layouts=16 agedAlias=true");
    }

    private static void checkSection(List<BlockState> states, int count) {
        var ids = new IdList<BlockState>();
        var air = Blocks.AIR.getDefaultState();
        ids.add(air);
        states.forEach(ids::add);
        var provider = PalettedContainer.PaletteProvider.BLOCK_STATE;
        var codec = PalettedContainer.createPalettedContainerCodec(ids, BlockState.CODEC, provider, air);
        var section = new PalettedContainer<>(ids, count == 1 ? states.get(0) : air, provider);
        var locks = new ArrayList<BlockPos>();
        for (int i = 0; i < Math.max(1, count - 1); i++) {
            // Visit non-consecutive cells on both sides of long boundaries, below Y=0.
            int cell = (i * 793 + 35) & 4095;
            int x = cell & 15, y = cell >> 8, z = (cell >> 4) & 15;
            section.set(x, y, z, states.get(i));
            locks.add(new BlockPos(-32 + x, -48 + y, 48 + z));
        }
        NbtCompound encoded = (NbtCompound) codec.encodeStart(NbtOps.INSTANCE, section)
                .getOrThrow(false, message -> { throw new AssertionError(message); });
        var palette = encoded.getList("palette", NbtElement.COMPOUND_TYPE);
        require(palette.size() == count, "Unexpected palette size " + palette.size());
        // Old saves also carry piece and sill, independent of the six remaining controls.
        for (int i = 0; i < palette.size(); i++) {
            var entry = palette.getCompound(i);
            if (!CANONICAL.toString().equals(entry.getString("Name"))) continue;
            var state = NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), entry);
            int index = states.indexOf(state);
            require(index >= 0, "Unknown saved window");
            if ((index & 1) == 0) entry.putString("Name", LEGACY.toString());
            // Sixteen different old rows can decode to one compact BlockState.
            // Their packed cell indices must still recover sixteen distinct locks.
            if (count == 17) entry.put("Properties", NbtHelper.fromBlockState(states.get(0)).getCompound("Properties"));
            var properties = entry.getCompound("Properties");
            properties.putString("piece", Piece.values()[(index % 16) / 2].asString());
            properties.putString("sill", Boolean.toString((index & 1) != 0));
        }
        var loaded = codec.parse(NbtOps.INSTANCE, encoded)
                .getOrThrow(false, message -> { throw new AssertionError(message); });
        NbtCompound sectionNbt = new NbtCompound();
        sectionNbt.putByte("Y", (byte) -3);
        sectionNbt.put("block_states", encoded);
        NbtList sections = new NbtList();
        sections.add(sectionNbt);
        NbtCompound chunk = new NbtCompound();
        chunk.put("sections", sections);

        BlockPos outside = locks.get(0).east(16);
        var saved = new NbtCompound();
        var scopes = new NbtCompound();
        saved.put("locks", scopes);
        var savedPositions = new ArrayList<>(locks);
        savedPositions.add(outside);
        scopes.putLongArray(WINDOW_FRENCH_GEORGIAN_SCOPE, savedPositions.stream().mapToLong(BlockPos::asLong).toArray());
        var storage = ClusterManualLockState.fromNbt(saved);
        require(storage.georgianLayout(locks.get(0)) == 17, "An old lock needs a layout");
        GeorgianWindowMigration.capture(storage, CHUNK, chunk, pos -> air);
        require(!storage.isDirty(), "A stale lock must not migrate a different block");
        if (count > 1) {
            var words = encoded.getLongArray("data");
            encoded.putLongArray("data", new long[0]);
            GeorgianWindowMigration.capture(storage, CHUNK, chunk, pos -> states.get(0));
            require(!storage.isDirty(), "Truncated section data was treated as a valid row");
            encoded.putLongArray("data", words);
        }
        GeorgianWindowMigration.capture(storage, CHUNK, chunk, pos ->
                loaded.get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15));
        require(storage.isDirty(), "Newly preserved layouts must be saved");
        var reload = ClusterManualLockState.fromNbt(storage.writeNbt(new NbtCompound()));
        for (int i = 0; i < locks.size(); i++) {
            BlockPos at = locks.get(i);
            require(loaded.get(at.getX() & 15, at.getY() & 15, at.getZ() & 15) == states.get(count == 17 ? 0 : i),
                    "Compact codec changed hinge, corner, facing, open, glass or sill side");
            require(reload.georgianLayout(at) == 1 + i % 16, "Lost manual layout at " + at);
        }
        require(reload.georgianLayout(outside) == 17, "Loading one chunk changed another chunk's lock");
        require(reload.georgianLayout(new BlockPos(-32, -48, 48)) == 0, "Automatic window gained a lock");
        GeorgianWindowMigration.capture(reload, CHUNK, chunk, pos -> {
            throw new AssertionError("A saved override must not be recomputed");
        });
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
