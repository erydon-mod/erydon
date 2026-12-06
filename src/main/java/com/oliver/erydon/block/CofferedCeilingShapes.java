package com.oliver.erydon.block;

import com.oliver.erydon.migration.ErydonIdMigration;
import net.minecraft.util.math.Box;
import net.minecraft.util.shape.VoxelShape;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Six shared layouts cover every colour, material and finish in the three ceiling styles. */
final class CofferedCeilingShapes {
    private static final Map<CofferedCeilingStyle, Layouts> STYLES = new EnumMap<>(CofferedCeilingStyle.class);

    private final VoxelShape[] attachments;
    private final AtomicReferenceArray<VoxelShape> shapes = new AtomicReferenceArray<>(256);
    private final int overhangMask;

    private CofferedCeilingShapes(VoxelShape panel, VoxelShape[] attachments) {
        this.attachments = attachments;
        shapes.set(0, panel);
        int outside = 0;
        for (int i = 0; i < attachments.length; i++) {
            Box box = attachments[i].getBoundingBox();
            if (box.minX < -1e-7 || box.minY < -1e-7 || box.minZ < -1e-7
                    || box.maxX > 1 + 1e-7 || box.maxY > 1 + 1e-7 || box.maxZ > 1 + 1e-7) {
                outside |= 1 << i;
            }
        }
        overhangMask = outside;
    }

    static CofferedCeilingShapes forBlockPath(String path) {
        String legacy = ErydonIdMigration.legacyResourcePath(path);
        CofferedCeilingStyle style = CofferedCeilingStyle.fromBlockPath(legacy);
        if (style == null) return null;
        synchronized (STYLES) {
            Layouts layouts = STYLES.computeIfAbsent(style, CofferedCeilingShapes::load);
            return CofferedCeilingStyle.materialPrefix(legacy).isEmpty() ? layouts.plain : layouts.decorated;
        }
    }

    boolean mayOverhang(int mask) {
        return (overhangMask & mask) != 0;
    }

    VoxelShape shape(int mask) {
        VoxelShape cached = shapes.get(mask);
        if (cached != null) return cached;
        synchronized (this) {
            cached = shapes.get(mask);
            if (cached == null) {
                var boxes = new ArrayList<double[]>();
                appendBoxes(boxes, shapes.get(0));
                for (int bits = mask; bits != 0; bits &= bits - 1) {
                    VoxelShape part = attachments[Integer.numberOfTrailingZeros(bits)];
                    appendBoxes(boxes, part);
                }
                cached = AlcoveVoxelShapes.fromBoxes(boxes, true);
                shapes.set(mask, cached);
            }
            return cached;
        }
    }

    private static Layouts load(CofferedCeilingStyle style) {
        String name = style.path();
        String ceiling = "ceiling/coffered/" + name + "/ceiling_coffered_" + name;
        String cornice = "cornice/" + name + "/cornice_" + name + "_";
        VoxelShape panel = model(ceiling);
        // The Modern straight stem's authored element file retains this original spelling.
        String straightStem = ceiling + (style == CofferedCeilingStyle.MODERN ? "_cornice_stem_stright" : "_cornice_stem");
        VoxelShape[] stems = rotations(model(straightStem), model(ceiling + "_cornice_stem_outer"));
        VoxelShape straightCornice = model(cornice + style.corniceSuffix(false));
        VoxelShape cornerCornice = model(cornice + style.corniceSuffix(true));
        for (int turn = 0; turn < style.outerCornerRotation(0) / 90; turn++) {
            cornerCornice = AuthoredModelShape.rotateClockwise(cornerCornice);
        }
        VoxelShape[] decorated = rotations(straightCornice, cornerCornice);
        for (int i = 0; i < decorated.length; i++) {
            var boxes = new ArrayList<double[]>();
            appendBoxes(boxes, stems[i]);
            appendBoxes(boxes, decorated[i]);
            decorated[i] = AlcoveVoxelShapes.fromBoxes(boxes, true);
        }
        return new Layouts(new CofferedCeilingShapes(panel, stems), new CofferedCeilingShapes(panel, decorated));
    }

    private static VoxelShape model(String path) {
        return AuthoredModelShape.load(path, element -> true);
    }

    private static void appendBoxes(ArrayList<double[]> boxes, VoxelShape part) {
        for (Box box : part.getBoundingBoxes()) {
            boxes.add(new double[]{box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ});
        }
    }

    private static VoxelShape[] rotations(VoxelShape straight, VoxelShape outer) {
        VoxelShape[] parts = new VoxelShape[8];
        parts[0] = straight;
        parts[4] = outer;
        for (int turn = 1; turn < 4; turn++) {
            parts[turn] = AuthoredModelShape.rotateClockwise(parts[turn - 1]);
            parts[turn + 4] = AuthoredModelShape.rotateClockwise(parts[turn + 3]);
        }
        return parts;
    }

    private record Layouts(CofferedCeilingShapes plain, CofferedCeilingShapes decorated) {}
}
