package com.oliver.erydon.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.NoticeScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.option.ChatVisibility;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.text.Text;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.StringJoiner;
import java.util.stream.Collectors;

/** Standalone copy of ERYDON's 1.20.1 client check. Only one family member registers it. */
public final class RendererNotice implements ClientModInitializer {
    private static final FabricLoader LOADER = FabricLoader.getInstance();
    private boolean shown;

    @Override
    public void onInitializeClient() {
        if (LOADER.getObjectShare().putIfAbsent("erydon:renderer_notice", Boolean.TRUE) == null) {
            ClientLifecycleEvents.CLIENT_STARTED.register(this::check);
        }
    }

    private void check(MinecraftClient client) {
        // Indigo and third-party renderers register in their own client entrypoints.
        if (RendererAccess.INSTANCE.getRenderer() != null) return;

        var features = Text.empty();
        // CLIENT_STARTED can precede language loading. Keep diagnostics independent of translations.
        var affected = new StringJoiner(", ");
        for (String id : List.of("erydon", "themelios", "daedalon", "oikos", "botanikos")) {
            if (!LOADER.isModLoaded(id)) continue;
            if (!features.getSiblings().isEmpty()) features.append(", ");
            features.append(Text.translatable("erydon_renderer." + id));
            affected.add(switch (id) {
                case "erydon" -> "masonry, columns, cornices, coping, windows and glazing";
                case "themelios" -> "inlays and connected stone";
                case "daedalon" -> "OBJ decor, lanterns and Glaux";
                case "oikos" -> "wood grain, joins, hidden doors and cabinet glass";
                case "botanikos" -> "lawns, hedges and plant variation";
                default -> id;
            });
        }
        var message = Text.translatable("erydon_renderer.impact", features).append("\n\n")
                .append(Text.translatable(LOADER.isModLoaded("sodium")
                        ? "erydon_renderer.sodium" : "erydon_renderer.fabric"));
        String versions = List.of("minecraft", "fabricloader", "fabric-api", "fabric-renderer-api-v1",
                "fabric-renderer-indigo", "sodium", "indium", "iris", "erydon", "themelios",
                "daedalon", "oikos", "botanikos", "lithotheca", "metrakron").stream()
                .map(id -> id + "=" + LOADER.getModContainer(id)
                        .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("absent"))
                .collect(Collectors.joining(" "));
        LoggerFactory.getLogger("ERYDON").warn("No Fabric renderer registered. Affected features: {}. "
                + "Restore Indigo with Fabric API 0.92.13 or use Sodium 0.5.13 with Indium 1.0.36 "
                + "for Fabric 1.20.1. Restart Minecraft. [{}]", affected, versions);

        // The title can be created before or after CLIENT_STARTED. Never replace a loading screen.
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!shown && screen instanceof TitleScreen) mc.send(() -> showOnTitle(mc, message));
        });
        showOnTitle(client, message);
        // Quick Play can skip the title entirely.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            if (!shown) {
                shown = true;
                if (mc.options.getChatVisibility().getValue() == ChatVisibility.HIDDEN) {
                    mc.getToastManager().add(SystemToast.create(mc, SystemToast.Type.PERIODIC_NOTIFICATION,
                            Text.translatable("erydon_renderer.title"), message));
                } else {
                    mc.inGameHud.getChatHud().addMessage(message);
                }
            }
        });
    }

    private void showOnTitle(MinecraftClient client, Text message) {
        if (shown || !(client.currentScreen instanceof TitleScreen title)) return;
        shown = true;
        client.setScreen(new NoticeScreen(() -> client.setScreen(title),
                Text.translatable("erydon_renderer.title"), message));
    }
}
