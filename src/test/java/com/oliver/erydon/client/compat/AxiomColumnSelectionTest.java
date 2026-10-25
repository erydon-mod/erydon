package com.oliver.erydon.client.compat;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.File;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class AxiomColumnSelectionTest {
    @Test void legacyBoxKeepsCornersAndCopiesSparseCellsForUndo() throws Exception {
        BlockPos hit = new BlockPos(-200, 96, 400);
        var original = new LegacyRestore(hit, hit, null);
        var state = new LegacySelection(original);
        var bridge = AxiomColumnSelection.resolve(Positions.class, LegacyRestore.class,
                LegacySelection.class, Visitor.class);
        assertSame(original, AxiomColumnSelection.complete(state, bridge,
                pos -> pos.equals(hit) ? List.of(hit, hit.up()) : List.of()));
        assertEquals(hit, state.value.pos1());
        assertEquals(hit, state.value.pos2());
        assertEquals(Set.of(hit.up()), state.value.set().cells);
        assertNull(original.set());
        var copy = (LegacyRestore) AxiomColumnSelection.copyRestore(state.value, bridge);
        copy.set().add(1, 2, 3);
        assertEquals(Set.of(hit.up()), state.value.set().cells);
    }

    @Test void axiomSixKeepsAbsoluteSparseCellsAndExistingFillAnchor() throws Exception {
        BlockPos hit = new BlockPos(250, 75, -340);
        BlockPos unrelated = new BlockPos(-100, 120, 30);
        BlockPos anchor = hit.east(3);
        Positions positions = new Positions();
        positions.cells.addAll(Set.of(hit, unrelated));
        var original = new CenteredRestore(null, null, positions, anchor);
        var state = new CenteredSelection(original);
        var bridge = centeredBridge();
        assertSame(original, AxiomColumnSelection.complete(state, bridge,
                pos -> pos.equals(hit) ? List.of(hit, hit.up()) : List.of()));
        assertEquals(Set.of(hit, hit.up(), unrelated), state.value.set().cells);
        assertEquals(Set.of(hit, unrelated), original.set().cells);
        assertEquals(anchor, state.value.setCenter());
        var copy = (CenteredRestore) AxiomColumnSelection.copyRestore(state.value, bridge);
        assertEquals(anchor, copy.setCenter());
        assertNotSame(state.value.set(), copy.set());
        bridge.restoreFrom().invoke(state, original);
        assertSame(original, state.value);
    }

    @Test void completingAnUnanchoredBoxSuppliesAnAnchorButCopyPreservesNull() throws Exception {
        BlockPos hit = new BlockPos(-40, 60, 20);
        var original = new CenteredRestore(hit, hit, null, null);
        var state = new CenteredSelection(original);
        var bridge = centeredBridge();
        assertNull(((CenteredRestore) AxiomColumnSelection.copyRestore(original, bridge)).setCenter());
        AxiomColumnSelection.complete(state, bridge,
                pos -> pos.equals(hit) ? List.of(hit, hit.up()) : List.of());
        assertEquals(hit, state.value.setCenter());
        assertEquals(Set.of(hit.up()), state.value.set().cells);
    }

    @Test void emptyCompletionAndUnavailableBridgeLeaveTheSelectionUntouched() throws Exception {
        var original = new CenteredRestore(null, null, new Positions(), null);
        var state = new CenteredSelection(original);
        assertNull(AxiomColumnSelection.complete(state, centeredBridge(), pos -> List.of()));
        assertNull(AxiomColumnSelection.complete(state, null, pos -> fail("Unsupported bridge must not scan")));
        assertSame(original, state.value);
        assertSame(original, AxiomColumnSelection.copyRestore(original, null));
        assertThrows(NoSuchMethodException.class,
                () -> AxiomColumnSelection.resolveRestore(String.class, Positions.class));
    }

    @Test void actualOptionalAxiomJarsSupportRestoreConstructionAndAnchorCopy() throws Exception {
        String selected = System.getenv("ERYDON_AXIOM_TEST_JARS");
        assumeTrue(selected != null && !selected.isBlank(), "Optional read-only Axiom JAR probes");
        for (String entry : selected.split(Pattern.quote(File.pathSeparator))) {
            Class<?> actualRestore = actualRestore(Path.of(entry));
            var api = AxiomColumnSelection.resolveRestore(actualRestore, Positions.class);
            BlockPos from = new BlockPos(100, 80, -100), to = from.up(), center = from.east(2);
            Positions positions = new Positions();
            positions.cells.add(from);
            Object value = api.create(from, to, positions, center);
            assertEquals(from, actualRestore.getMethod("pos1").invoke(value), entry);
            assertEquals(to, actualRestore.getMethod("pos2").invoke(value), entry);
            assertSame(positions, actualRestore.getMethod("set").invoke(value), entry);
            assertEquals(api.centerAccessor() == null ? null : center, api.center(value), entry);
        }
    }

    private static AxiomColumnSelection.Bridge centeredBridge() throws Exception {
        return AxiomColumnSelection.resolve(Positions.class, CenteredRestore.class,
                CenteredSelection.class, Visitor.class);
    }

    // Exercise the real release record bytecode without loading Axiom's client or graphics.
    // Only its Minecraft/PositionSet type names change to these development test types.
    private static Class<?> actualRestore(Path jar) throws Exception {
        String name = "com/moulberry/axiom/buildertools/BuilderToolSelectionState$Restore";
        byte[] source;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            source = zip.getInputStream(zip.getEntry(name + ".class")).readAllBytes();
        }
        ClassWriter writer = new ClassWriter(0);
        ClassVisitor standalone = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public void visitNestHost(String ignored) { }
            @Override public void visitInnerClass(String n, String o, String i, int a) { }
        };
        new ClassReader(source).accept(new ClassRemapper(standalone, new Remapper() {
            @Override public String map(String internal) {
                if (internal.equals(name)) return "com/oliver/erydon/client/compat/ActualAxiomRestore";
                if (internal.equals("net/minecraft/class_2338")) return "net/minecraft/util/math/BlockPos";
                if (internal.equals("com/moulberry/axiom/collections/PositionSet"))
                    return Positions.class.getName().replace('.', '/');
                return internal;
            }
        }), 0);
        class ProbeLoader extends ClassLoader {
            ProbeLoader() { super(AxiomColumnSelectionTest.class.getClassLoader()); }
            Class<?> loadRecord() { byte[] b = writer.toByteArray(); return defineClass(null, b, 0, b.length); }
        }
        return new ProbeLoader().loadRecord();
    }

    public interface Visitor { void accept(int x, int y, int z); }
    public static final class Positions {
        final Set<BlockPos> cells = new HashSet<>();
        public Positions() { }
        public boolean add(int x, int y, int z) { return cells.add(new BlockPos(x, y, z)); }
        public Positions copy() { Positions copy = new Positions(); copy.cells.addAll(cells); return copy; }
        public void forEach(Visitor visitor) { cells.forEach(p -> visitor.accept(p.getX(), p.getY(), p.getZ())); }
    }
    public record LegacyRestore(BlockPos pos1, BlockPos pos2, Positions set) { }
    public record CenteredRestore(BlockPos pos1, BlockPos pos2, Positions set, BlockPos setCenter) { }
    public static final class LegacySelection {
        LegacyRestore value;
        LegacySelection(LegacyRestore value) { this.value = value; }
        public LegacyRestore getSelectionRestore() { return value; }
        public void restoreFrom(LegacyRestore value) { this.value = value; }
    }
    public static final class CenteredSelection {
        CenteredRestore value;
        CenteredSelection(CenteredRestore value) { this.value = value; }
        public CenteredRestore getSelectionRestore() { return value; }
        public void restoreFrom(CenteredRestore value) { this.value = value; }
    }
}
