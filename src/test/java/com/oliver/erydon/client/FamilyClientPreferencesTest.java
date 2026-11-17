package com.oliver.erydon.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FamilyClientPreferencesTest {
    @TempDir Path directory;

    @Test
    void missingPreferenceDoesNotCreateAFile() {
        Path file = directory.resolve("preferences.properties");
        assertTrue(FamilyClientPreferences.read(file));
        assertFalse(Files.exists(file));
    }

    @Test
    void savedNoticePreservesOtherFamilyPreferencesAndLeavesNoStagingFile() throws Exception {
        Path file = directory.resolve("preferences.properties");
        Files.writeString(file, "future.preference=Crème 日本語\nshow_resource_pack_notice=true\n");
        assertTrue(FamilyClientPreferences.save(file, false));
        assertFalse(FamilyClientPreferences.read(file));
        assertTrue(Files.readString(file).contains("future.preference=Crème 日本語"));
        try (var children = Files.list(directory)) { assertEquals(1, children.count()); }
        assertTrue(FamilyClientPreferences.save(file, true));
        assertTrue(FamilyClientPreferences.read(file));
    }

    @Test
    void malformedBooleanKeepsSafeDefault() throws Exception {
        Path file = directory.resolve("preferences.properties");
        Files.writeString(file, "show_resource_pack_notice=invalid\n");
        assertTrue(FamilyClientPreferences.read(file));
    }
}
