package com.oliver.erydon.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.Direction;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Flat normals and a continuous projection per unit-cell plane, independent of the material sprite. */
final class PlanarMeshFace {
    private final int[] data = new int[32];
    private final Direction direction;

    PlanarMeshFace(JsonArray points) {
        if (points.size() != 3 && points.size() != 4) throw new IllegalArgumentException("Invalid mesh face");
        var a = point(points, 0);
        var b = point(points, 1);
        var c = point(points, 2);
        var normal = b.sub(a).cross(c.sub(a));
        if (!(normal.lengthSquared() > 1e-20f) || !normal.isFinite())
            throw new IllegalArgumentException("Degenerate mesh face");
        normal.normalize();
        direction = Direction.getFacing(normal.x, normal.y, normal.z);
        int packed = (Math.round(normal.x * 127) & 255) | (Math.round(normal.y * 127) & 255) << 8
                | (Math.round(normal.z * 127) & 255) << 16;
        for (int i = 0; i < 4; i++) {
            // A,B,C,A keeps the first triangle valid on both renderer AO diagonals.
            var point = point(points, i % points.size());
            float u = switch (direction) {
                case NORTH -> 1 - point.x;
                case EAST -> 1 - point.z;
                case WEST -> point.z;
                default -> point.x;
            };
            float v = switch (direction) {
                case UP -> point.z;
                case DOWN -> 1 - point.z;
                default -> 1 - point.y;
            };
            int at = i * 8;
            data[at] = Float.floatToRawIntBits(point.x);
            data[at + 1] = Float.floatToRawIntBits(point.y);
            data[at + 2] = Float.floatToRawIntBits(point.z);
            data[at + 3] = -1;
            data[at + 4] = Float.floatToRawIntBits(u);
            data[at + 5] = Float.floatToRawIntBits(v);
            data[at + 7] = packed;
        }
    }

    private static org.joml.Vector3f point(JsonArray points, int index) {
        var p = points.get(index).getAsJsonArray();
        return new org.joml.Vector3f(p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()).div(16);
    }

    Direction direction() { return direction; }

    BakedQuad bake(Sprite sprite) {
        int[] bound = data.clone();
        for (int i = 0; i < 32; i += 8) {
            bound[i + 4] = Float.floatToRawIntBits(sprite.getFrameU(Float.intBitsToFloat(data[i + 4]) * 16));
            bound[i + 5] = Float.floatToRawIntBits(sprite.getFrameV(Float.intBitsToFloat(data[i + 5]) * 16));
        }
        return new BakedQuad(bound, -1, direction, sprite, true);
    }

    static boolean matches(JsonObject entry, byte[] source) {
        return digest(source).equals(entry.get("sha256").getAsString());
    }

    static String digest(byte[] source) {
        byte[] normalized = new String(source, StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n').getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
