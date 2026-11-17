package com.oliver.erydon;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.util.Properties;

/** Runs only inside the isolated settings probe's game directory. */
public final class ErydonConfigPersistenceLaunchChecks {
    private ErydonConfigPersistenceLaunchChecks() { }

    public static void run() throws Exception {
        var client = ErydonConfig.clientSettings();
        var server = ErydonConfig.authoritativeServerSettings();
        var config = FabricLoader.getInstance().getConfigDir();
        Files.createDirectories(config);
        var clientFile = config.resolve("erydon-client.properties");
        var serverFile = config.resolve("erydon-server.properties");
        Files.writeString(clientFile, "erydon.debug.ctm=true\n");
        Files.writeString(serverFile, "erydon.loading_message.social.discord=false\nerydon.loading_message.suggestions.recalc=false\n");
        require(ErydonConfig.replaceClientSettings(client), "Client settings did not save");
        require(ErydonConfig.replaceServerSettings(server), "Server settings did not save");
        Properties savedClient = new Properties(), savedServer = new Properties();
        try (var input = Files.newInputStream(clientFile)) { savedClient.load(input); }
        try (var input = Files.newInputStream(serverFile)) { savedServer.load(input); }
        require(!savedClient.containsKey("erydon.debug.ctm"), "Retired CTM key was written again");
        require(!savedServer.containsKey("erydon.loading_message.social.discord"), "Retired advert key was written again");
        require(!savedServer.containsKey("erydon.loading_message.suggestions.recalc"), "Retired recalc advert key was written again");
        require(Integer.toString(server.cofferedCeilingLightLevel()).equals(savedServer.getProperty("erydon.light.coffered_ceiling.level")),
                "Live lighting preference was lost while removing retired keys");
        require(client.equals(ErydonConfig.clientSettings()) && server.equals(ErydonConfig.authoritativeServerSettings()),
                "Saving changed an unrelated in-memory preference");
        System.out.println("ERYDON_CONFIG_PERSISTENCE_OK: retired keys removed, current snapshots preserved");
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
