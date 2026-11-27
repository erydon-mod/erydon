package com.oliver.erydon.client;

import com.oliver.erydon.mixin.client.PropertyPickInvoker;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Util;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Method;

/** Observe a solitary left Ctrl tap without consuming the sprint binding or a keyboard/mouse chord. */
public final class ErydonPropertyPickGesture {
    private static final long TAP_MILLIS = 350;
    private static BlockPos target;
    private static World sourceWorld;
    private static long started;
    private static int slot;
    private static ItemStack before = ItemStack.EMPTY;
    private static boolean copying;

    private ErydonPropertyPickGesture() { }

    public static boolean isCopying() { return copying; }

    public static void cancel() {
        target = null;
        sourceWorld = null;
        before = ItemStack.EMPTY;
    }

    public static void key(long window, int key, int action, int modifiers) {
        if (key != GLFW.GLFW_KEY_LEFT_CONTROL || action == GLFW.GLFW_REPEAT) {
            if (action != GLFW.GLFW_RELEASE) cancel();
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (action == GLFW.GLFW_RELEASE && target == null) return;
        if (client.getWindow().getHandle() != window || !client.isWindowFocused() || client.currentScreen != null
                || client.player == null || client.world == null || !client.player.getAbilities().creativeMode
                || !(client.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !"erydon".equals(Registries.BLOCK.getId(client.world.getBlockState(hit.getBlockPos()).getBlock()).getNamespace())) {
            cancel();
            return;
        }
        if (action == GLFW.GLFW_PRESS) {
            cancel();
            if ((modifiers & (GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SUPER)) != 0
                    || anotherInputHeld(window) || client.player.isSprinting()) return;
            target = hit.getBlockPos().toImmutable();
            sourceWorld = client.world;
            started = Util.getMeasuringTimeMs();
            slot = client.player.getInventory().selectedSlot;
            before = client.player.getMainHandStack().copy();
        } else if (action == GLFW.GLFW_RELEASE) {
            boolean same = sourceWorld == client.world && target.equals(hit.getBlockPos())
                    && Util.getMeasuringTimeMs() - started <= TAP_MILLIS && slot == client.player.getInventory().selectedSlot
                    && ItemStack.areEqual(before, client.player.getMainHandStack());
            cancel();
            if (!same) return;
            if (FabricLoader.getInstance().isModLoaded("axiom")) {
                Axiom.pick(client, hit.getBlockPos());
            } else {
                copying = true;
                try {
                    ((PropertyPickInvoker) client).erydon$pickBlock();
                } finally {
                    copying = false;
                }
            }
        }
    }

    private static boolean anotherInputHeld(long window) {
        // Poll only when starting a candidate tap. This includes rebound movement keys.
        for (int key = GLFW.GLFW_KEY_SPACE; key <= GLFW.GLFW_KEY_LAST; key++) {
            if (key != GLFW.GLFW_KEY_LEFT_CONTROL && GLFW.glfwGetKey(window, key) == GLFW.GLFW_PRESS) return true;
        }
        for (int button = 0; button <= GLFW.GLFW_MOUSE_BUTTON_LAST; button++) {
            if (GLFW.glfwGetMouseButton(window, button) == GLFW.GLFW_PRESS) return true;
        }
        return false;
    }

    private static final class Axiom {
        private static boolean reportedFailure;
        private static final Method EDITOR = method("editor.EditorUI", "isActive");
        private static final Method TOOL = method("buildertools.BuilderToolManager", "isToolSlotActive");
        private static final Method PICK = method("GeneralGameFeatures", "tryAxiomPickBlock",
                ClientPlayerEntity.class, World.class, BlockPos.class, boolean.class, boolean.class, boolean.class);

        private static Method method(String owner, String name, Class<?>... types) {
            try {
                return Class.forName("com.moulberry.axiom." + owner).getMethod(name, types);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private static void pick(MinecraftClient client, BlockPos pos) {
            if (EDITOR == null || TOOL == null || PICK == null) return;
            try {
                if (!(boolean) EDITOR.invoke(null) && !(boolean) TOOL.invoke(null)) {
                    // Axiom checks its current game mode, permissions and server handshake.
                    PICK.invoke(null, client.player, client.world, pos, true, true, true);
                }
            } catch (ReflectiveOperationException error) {
                if (!reportedFailure) {
                    reportedFailure = true;
                    com.oliver.erydon.Erydon.LOGGER.warn("Could not use Axiom's exact block picker", error);
                }
            }
        }
    }
}
