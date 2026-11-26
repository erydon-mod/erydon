package com.oliver.erydon.client.pom.ordinary;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

/** Capture the actual GPU level sampled with texelFetch, once per ERYDON lookup-texture upload. */
final class UploadedMetalAtlas {
    private UploadedMetalAtlas() {}

    static PackedMetalAtlas read(int texture) {
        if (texture == 0 || !GL11C.glIsTexture(texture)) return null;
        int previous = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        try {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
            return readBound();
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, previous);
        }
    }

    private static PackedMetalAtlas readBound() {
        int target = GL11C.GL_TEXTURE_2D;
        int width = GL11C.glGetTexLevelParameteri(target, 0, GL11C.GL_TEXTURE_WIDTH);
        int height = GL11C.glGetTexLevelParameteri(target, 0, GL11C.GL_TEXTURE_HEIGHT);
        if (width != 1024 || height < 1 || height > 8192
                || GL11C.glGetTexParameteri(target, GL12C.GL_TEXTURE_BASE_LEVEL) != 0) return null;
        var caps = GL.getCapabilities();
        if ((caps.OpenGL33 || caps.GL_ARB_texture_swizzle)
                && (GL11C.glGetTexParameteri(target, GL33C.GL_TEXTURE_SWIZZLE_R) != GL11C.GL_RED
                || GL11C.glGetTexParameteri(target, GL33C.GL_TEXTURE_SWIZZLE_G) != GL11C.GL_GREEN
                || GL11C.glGetTexParameteri(target, GL33C.GL_TEXTURE_SWIZZLE_B) != GL11C.GL_BLUE
                || GL11C.glGetTexParameteri(target, GL33C.GL_TEXTURE_SWIZZLE_A) != GL11C.GL_ALPHA)) return null;
        int internal = GL11C.glGetTexLevelParameteri(target, 0, GL11C.GL_TEXTURE_INTERNAL_FORMAT);
        if (internal != GL11C.GL_RGBA && internal != GL11C.GL_RGBA8) return null;
        int packBuffer = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        int skipRows = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_ROWS);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_PIXELS);
        int rowLength = GL11C.glGetInteger(GL11C.GL_PACK_ROW_LENGTH);
        var pixels = MemoryUtil.memCalloc(width * height * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        try {
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, 0);
            GL11C.glGetTexImage(target, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
            return PackedMetalAtlas.read(width, height, address -> pixels.getInt(address * Integer.BYTES));
        } finally {
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, rowLength);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, skipPixels);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, skipRows);
            GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, packBuffer);
            MemoryUtil.memFree(pixels);
        }
    }
}
