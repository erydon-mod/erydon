package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.ColumnComponents;
import com.oliver.erydon.block.CopingDesign;
import com.oliver.erydon.client.pom.ColumnMeshNormalTransport;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

/** Only the family is fixed. Mesh tags and authored planes can change on every quad. */
record SynapheiaProjection(boolean column, boolean cornice, boolean coping) {
    static SynapheiaProjection forBlock(Identifier id) {
        return new SynapheiaProjection(isColumn(id), isCornice(id), isCoping(id));
    }

    private static boolean isColumn(Identifier id) {
        if (id == null || !Erydon.MOD_ID.equals(id.getNamespace())) return false;
        String path = id.getPath();
        return path.endsWith("_column_circular_double") || ColumnComponents.pilaster(path)
                || path.endsWith("_ektabron");
    }

    private static boolean isCornice(Identifier id) {
        return id != null && Erydon.MOD_ID.equals(id.getNamespace()) && id.getPath().contains("_cornice_");
    }

    private static boolean isCoping(Identifier id) {
        return id != null && Erydon.MOD_ID.equals(id.getNamespace())
                && CopingDesign.fromBlockPath(id.getPath()) != null;
    }

    static Direction face(Identifier id, SynapheiaProjection prepared, Direction lightingFace,
                          Direction authoredFace, int tag) {
        if (prepared == null ? isColumn(id) : prepared.column) {
            Direction columnPlane = ColumnMeshNormalTransport.projectionFace(tag);
            if (columnPlane != null) return columnPlane;
        }
        Direction stored = CopingTexturePlane.face(tag);
        if (stored != null && (prepared == null ? isCornice(id) : prepared.cornice)) return stored;
        if (prepared == null ? isCoping(id) : prepared.coping) {
            return stored != null ? stored : authoredFace != null ? authoredFace : lightingFace;
        }
        return lightingFace;
    }
}
