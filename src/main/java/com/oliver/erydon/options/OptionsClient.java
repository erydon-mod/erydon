package com.oliver.erydon.options;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.item.BlockItem;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;
import java.util.List;
import java.util.Map;
import java.util.function.*;

/** One remappable binding, with independently installed and versioned providers. */
public final class OptionsClient implements ClientModInitializer {
    private static final String API = "erydon:options/v1/";
    @Override public void onInitializeClient() {
        var loader = FabricLoader.getInstance();
        var share = loader.getObjectShare();
        share.put(API + Options.ID, (Function<BlockPos, Map<String,Object>>) OptionsClient::model);
        if (!loader.isModLoaded("oikos") && share.putIfAbsent(API + "owner", Options.ID) == null) {
            var key = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.erydon.options",
                    GLFW.GLFW_KEY_J, "key.categories.gameplay"));
            bind(key);
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                while (key.wasPressed()) {
                    if (mc.currentScreen == null && mc.player != null && !Screen.hasShiftDown()) openTarget(mc);
                }
            });
        }
        ItemTooltipCallback.EVENT.register((stack, context, lines) -> {
            if (!(stack.getItem() instanceof BlockItem item) || !Options.owns(item.getBlock().getDefaultState())) return;
            var client = MinecraftClient.getInstance();
            if (client.player == null || !client.player.isCreative() || !(share.get(API + "key") instanceof KeyBinding key)) return;
            var state = item.getBlock().getDefaultState();
            if (!state.getProperties().isEmpty() && !OptionPolicy.controls(client.world, client.player.getBlockPos(), state).isEmpty())
                lines.add(FamilyUi.text(key.getBoundKeyLocalizedText().getString() + " · Block options").copy().formatted(Formatting.DARK_GRAY));
        });
    }

    public static void bind(KeyBinding key) {
        FabricLoader.getInstance().getObjectShare().put(API + "key", key);
    }

    @SuppressWarnings("unchecked")
    public static Draft at(BlockPos pos) {
        var mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || !mc.player.isCreative() || !mc.world.isChunkLoaded(pos)) return null;
        String id = Registries.BLOCK.getId(mc.world.getBlockState(pos).getBlock()).getNamespace();
        Object factory = FabricLoader.getInstance().getObjectShare().get(API + id);
        if (!(factory instanceof Function<?, ?>)) return null;
        var model = ((Function<BlockPos, Map<String,Object>>)factory).apply(pos);
        return model == null ? null : new Draft(model);
    }

    public static boolean openTarget(MinecraftClient mc) {
        if (!(mc.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return false;
        Draft draft = at(hit.getBlockPos());
        if (draft == null) return false;
        mc.setScreen(new OptionsScreen(draft));
        return true;
    }

    static String value(BlockState state, Property<?> property) {

        if (!state.contains(property)) return "Adjust";
        Object v = state.get(property);
        return v instanceof Boolean b ? (b ? "On" : "Off") : Draft.title(v.toString());
    }

    private static Map<String,Object> model(BlockPos hit) {
        var mc = MinecraftClient.getInstance();
        var world = mc.world;
        if (world == null || !ClientPlayNetworking.canSend(Options.CHANNEL)) return null;
        var pos = OptionPolicy.anchor(world, hit);
        if (pos == null || !world.isChunkLoaded(pos)) return null;
        var start = world.getBlockState(pos);
        if (!Options.owns(start) || OptionPolicy.controls(world, pos, start).isEmpty()) return null;
        Predicate<List<BlockState>> send = path -> {
            if (world != mc.world || !world.isChunkLoaded(pos) || world.getBlockState(pos) != start
                    || !ClientPlayNetworking.canSend(Options.CHANNEL)) return false;
            var buf = PacketByteBufs.create();
            buf.writeBlockPos(hit).writeBlockPos(pos).writeVarInt(Block.getRawIdFromState(start));
            buf.writeVarInt(path.size());
            for (var state : path) buf.writeVarInt(Block.getRawIdFromState(state));
            ClientPlayNetworking.send(Options.CHANNEL, buf);
            return true;
        };
        return Map.of("pos", pos, "state", start, "submit", send,
                "label", (BiFunction<BlockState,Property<?>,String>) OptionsClient::value,
                "controls", (Function<BlockState,List<Property<?>>>) s -> OptionPolicy.controls(world, pos, s),
                "choices", (BiFunction<BlockState,Property<?>,List<BlockState>>) (s,p) -> OptionPolicy.choices(world, pos, s, p));
    }
}
