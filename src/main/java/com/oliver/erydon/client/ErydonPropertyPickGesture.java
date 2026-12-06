package com.oliver.erydon.client;

import com.oliver.erydon.mixin.client.PropertyPickInvoker;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.registry.Registries;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Copy a configured family block using left Ctrl+C in Creative. */
public final class ErydonPropertyPickGesture {
    private static final int OTHER_MODIFIERS = GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SUPER;
    private static final boolean HAS_CONQUEST = FabricLoader.getInstance().isModLoaded("conquest");
    private static boolean copying;

    private ErydonPropertyPickGesture() { }

    public static boolean isCopying() {
        // Conquest's Ctrl-modified pick normally drops facing. Family picks carry the complete owner state.
        if (copying || !HAS_CONQUEST) return copying;
        MinecraftClient client = MinecraftClient.getInstance();
        return client.player != null && client.player.getAbilities().creativeMode && client.currentScreen == null
                && GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS
                && !Screen.hasAltDown() && !Screen.hasShiftDown();
    }

    static boolean isCopyPress(int key, int action, int modifiers) {
        return key == GLFW.GLFW_KEY_C && action == GLFW.GLFW_PRESS
                && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && (modifiers & OTHER_MODIFIERS) == 0;
    }

    public static void key(long window, int key, int action, int modifiers) {
        if (!isCopyPress(key, action, modifiers)) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.getWindow().getHandle() != window || !client.isWindowFocused() || client.currentScreen != null
                || client.player == null || client.world == null || !client.player.getAbilities().creativeMode
                || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_CONTROL) != GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_F3) == GLFW.GLFW_PRESS
                || !(client.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !"erydon".equals(Registries.BLOCK.getId(client.world.getBlockState(hit.getBlockPos()).getBlock()).getNamespace())) {
            return;
        }
        if (FabricLoader.getInstance().isModLoaded("axiom") && Axiom.ownsInput()) return;
        // The ordinary pick pipeline also reaches extended hotbars.
        copying = true;
        try {
            ((PropertyPickInvoker) client).erydon$pickBlock();
        } finally {
            copying = false;
        }
    }

    private static final class Axiom {
        private static boolean reportedFailure;
        private static final Method EDITOR = method("editor.EditorUI", "isActive");
        private static final Method TOOL = method("buildertools.BuilderToolManager", "isToolSlotActive");
        private static final Method ACTIVE = method("AxiomClient", "isAxiomActive");
        private static final Field COPY_INGAME = copyKeyField();

        private static Method method(String owner, String name) {
            try {
                return Class.forName("com.moulberry.axiom." + owner).getMethod(name);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private static Field copyKeyField() {
            try {
                return Class.forName("com.moulberry.axiom.editor.keybinds.Keybinds").getField("COPY_INGAME");
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private static boolean ownsInput() {
            if (EDITOR == null || TOOL == null) return true;
            try {
                if ((boolean) EDITOR.invoke(null) || (boolean) TOOL.invoke(null)) return true;
                if (ACTIVE == null || COPY_INGAME == null || !(boolean) ACTIVE.invoke(null)) return false;
                // Active Axiom already handles this chord on its next tick, including family properties.
                Object binding = COPY_INGAME.get(null);
                // Axiom names the physical Control modifier "super" on macOS.
                String physicalCtrlC = MinecraftClient.IS_SYSTEM_MAC ? "super+c" : "ctrl+c";
                return physicalCtrlC.equals(binding.getClass().getMethod("toConfigValue").invoke(binding));
            } catch (ReflectiveOperationException error) {
                if (!reportedFailure) {
                    reportedFailure = true;
                    com.oliver.erydon.Erydon.LOGGER.warn("Could not check Axiom's copy shortcut ownership", error);
                }
                return true;
            }
        }
    }
}
