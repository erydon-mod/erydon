package com.oliver.erydon.compat.lithium;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class LithiumCollisionLookupCompat {
    public static final String PREDICATE = "me.jellysquid.mods.lithium.common.block.BlockStateFlags$6";
    private static final String HELPER = "me.jellysquid.mods.lithium.common.reflection.ReflectionUtil";

    private LithiumCollisionLookupCompat() {}

    public static boolean supported() {
        // The 0.11.3 and 0.11.4 Fabric releases ship identical caller and helper classes.
        // Check both: a changed helper could return false for a transient failure.
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return matches(sha256, PREDICATE, "363d79ae3aa4f9d0ae473cfa36d337afa5810a0ca61d0ce15d5dfddba6bb5ca6")
                    && matches(sha256, HELPER, "68d39a3d86670c7b9356b37b42712ff9c5c412eedca0348e566483149758f0fb");
        } catch (IOException | NoSuchAlgorithmException e) {
            return false;
        }
    }

    private static boolean matches(MessageDigest sha256, String type, String expected) throws IOException {
        String path = "/" + type.replace('.', '/') + ".class";
        try (var input = LithiumCollisionLookupCompat.class.getResourceAsStream(path)) {
            return input != null && expected.equals(HexFormat.of().formatHex(sha256.digest(input.readAllBytes())));
        }
    }
}
