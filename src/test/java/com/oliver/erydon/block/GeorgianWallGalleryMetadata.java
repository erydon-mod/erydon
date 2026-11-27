package com.oliver.erydon.block;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Prepare this disposable dedicated-server save for inspection in the singleplayer world list. */
public final class GeorgianWallGalleryMetadata {
    private static final String TITLE = "ERYDON Georgian Stair Gallery";

    public static void main(String[] args) throws IOException {
        if (args.length != 0) throw new IllegalArgumentException("Run from the completed gallery fixture directory.");
        prepare(Path.of("."));
    }

    static void prepare(Path fixture) throws IOException {
        if (!Files.isRegularFile(fixture.resolve("gallery-key.txt")) ||
                !Files.isRegularFile(fixture.resolve("gallery-report.txt"))) {
            throw new IOException("Missing Georgian gallery report or coordinate key");
        }
        Path level = fixture.resolve("world/level.dat");
        NbtCompound root;
        try (var input = Files.newInputStream(level)) {
            root = NbtIo.readCompressed(input);
        }
        NbtCompound data = root.getCompound("Data");
        if (!data.contains("LevelName") || !data.contains("DataVersion")) throw new IOException("Missing world metadata");
        data.putString("LevelName", TITLE);
        data.putBoolean("allowCommands", true);
        Path staged = Files.createTempFile(level.getParent(), "gallery-metadata-", ".tmp");
        try {
            try (var output = Files.newOutputStream(staged)) {
                NbtIo.writeCompressed(root, output);
            }
            try (var input = Files.newInputStream(staged)) {
                var saved = NbtIo.readCompressed(input).getCompound("Data");
                if (!TITLE.equals(saved.getString("LevelName")) || !saved.getBoolean("allowCommands")) {
                    throw new IOException("Gallery metadata did not round-trip");
                }
            }
            Files.move(staged, level, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }
}
