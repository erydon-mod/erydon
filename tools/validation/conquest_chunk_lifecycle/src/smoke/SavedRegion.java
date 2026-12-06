package smoke;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.math.BlockPos;

import java.io.DataInputStream;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.InflaterInputStream;

/** Independent disk check after the dedicated JVM exits. Decode the exact palette slot at each test position. */
public final class SavedRegion {
    private record Expected(BlockPos position, String id, Map<String, String> properties) {}

    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args[0]);
        var base = new BlockPos(17935, 165, 18063);
        List<Expected> expected = List.of(
                new Expected(base, "erydon:aganite_alcove_georgian", Map.of("facing", "south", "span", "single", "part", "single")),
                new Expected(base.down(8), "erydon:aganite_stairs_spiral_large", Map.of("facing", "west", "part", "b", "cap", "true")),
                new Expected(base.north(5), "erydon:aganite_wall_georgian", Map.of("east", "low")),
                new Expected(base.north(5).east(), "erydon:aganite_wall_georgian", Map.of("west", "low")),
                new Expected(base.west(5), "erydon:aganite_light_wall", Map.of("lit", "true")),
                new Expected(base.west(5).north(3), "daedalon:aganite_hedra", Map.of("width", "3")),
                new Expected(base.west(7).north(7), "minecraft:oak_leaves", Map.of("persistent", "true")),
                new Expected(base.north(7).down(16), "erydon:cornice_assembly", Map.of())
        );
        Map<Long, NbtCompound> chunks = new HashMap<>();
        for (Expected block : expected) {
            var pos = block.position;
            int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
            long key = net.minecraft.util.math.ChunkPos.toLong(cx, cz);
            var chunk = chunks.get(key);
            if (chunk == null) {
                chunk = readChunk(directory, cx, cz);
                chunks.put(key, chunk);
            }
            var sections = chunk.getList("sections", NbtElement.COMPOUND_TYPE);
            var section = sections.stream().map(NbtCompound.class::cast)
                    .filter(s -> s.getByte("Y") == pos.getY() >> 4).findFirst().orElseThrow();
            var storage = section.getCompound("block_states");
            var palette = storage.getList("palette", NbtElement.COMPOUND_TYPE);
            int offset = (pos.getY() & 15) * 256 + (pos.getZ() & 15) * 16 + (pos.getX() & 15);
            int index = 0;
            if (palette.size() > 1) {
                int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(palette.size() - 1));
                int perLong = Long.SIZE / bits;
                long packed = storage.getLongArray("data")[offset / perLong];
                index = (int) ((packed >>> (offset % perLong * bits)) & ((1L << bits) - 1));
            }
            var state = palette.getCompound(index);
            if (!state.getString("Name").equals(block.id)) throw new AssertionError(pos + " saved as " + state);
            var values = state.getCompound("Properties");
            for (var entry : block.properties.entrySet()) {
                if (!values.getString(entry.getKey()).equals(entry.getValue())) throw new AssertionError(pos + " saved with " + values);
            }
            System.out.println(pos + " " + state);
            if (block.id.equals("erydon:cornice_assembly")) verifyPaidParts(chunk, pos);
        }
        System.out.println("ERYDON_CONQUEST_DISK_OK chunks=" + chunks.size() + " exactBlockPositions=" + expected.size());
    }

    private static void verifyPaidParts(NbtCompound chunk, BlockPos pos) {
        var carrier = chunk.getList("block_entities", NbtElement.COMPOUND_TYPE).stream().map(NbtCompound.class::cast)
                .filter(tag -> tag.getInt("x") == pos.getX() && tag.getInt("y") == pos.getY() && tag.getInt("z") == pos.getZ()
                        && tag.getString("id").equals("erydon:cornice_assembly")).findFirst().orElseThrow();
        var cornices = carrier.getList("Cornices", NbtElement.COMPOUND_TYPE);
        var cornice = cornices.getCompound(0);
        var cover = carrier.getCompound("Cover");
        if (cornices.size() != 1 || !cornice.getString("Name").equals("erydon:glacium_cornice_modern")
                || !cornice.getCompound("Properties").getString("facing").equals("east")
                || !cornice.getCompound("Properties").getString("shape").equals("straight")
                || !cover.getString("Name").equals("erydon:cover_white")
                || !cover.getCompound("Properties").getString("size").equals("small")
                || !cover.getCompound("Properties").getString("facing").equals("up"))
            throw new AssertionError("Saved carrier contents differ: " + carrier);
        System.out.println("Saved carrier parts " + cornice + " and " + cover);
    }

    private static NbtCompound readChunk(Path regionDir, int cx, int cz) throws Exception {
        Path file = regionDir.resolve("r." + (cx >> 5) + "." + (cz >> 5) + ".mca");
        try (var region = new RandomAccessFile(file.toFile(), "r")) {
            region.seek(4L * ((cx & 31) + (cz & 31) * 32));
            int firstSector = region.readInt() >>> 8;
            if (firstSector == 0) throw new AssertionError("Missing chunk " + cx + "," + cz);
            region.seek(4096L * firstSector);
            int length = region.readInt();
            if (region.readUnsignedByte() != 2 || length <= 1) throw new AssertionError("Expected a zlib-compressed 1.20.1 chunk");
            byte[] bytes = new byte[length - 1];
            region.readFully(bytes);
            try (var input = new DataInputStream(new InflaterInputStream(new java.io.ByteArrayInputStream(bytes)))) {
                var data = NbtIo.read(input);
                if (data.getInt("xPos") != cx || data.getInt("zPos") != cz) throw new AssertionError("Incorrect region slot");
                return data;
            }
        }
    }
}
