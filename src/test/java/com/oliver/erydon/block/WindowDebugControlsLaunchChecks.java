package com.oliver.erydon.block;

import com.mojang.authlib.GameProfile;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DebugStickItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldAccess;

import java.util.Map;

/** Exercise the actual mixed-in debug stick, including its remembered-property behaviour. */
public final class WindowDebugControlsLaunchChecks {
    private WindowDebugControlsLaunchChecks() { }

    public static void run(WindowFrenchGeorgianBlock french) throws Exception {
        var arch = Registry.register(Registries.BLOCK, new Identifier("erydon", "window_debug_probe_arch"),
                new WindowArchBlock(Block.Settings.copy(Blocks.STONE)));
        var world = CorniceAssemblyLaunchChecks.world();
        var states = world.states;
        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Player player = (Player) ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(Player.class);
        player.level = world;
        var use = DebugStickItem.class.getDeclaredMethod("use", PlayerEntity.class, BlockState.class,
                WorldAccess.class, BlockPos.class, boolean.class, ItemStack.class);
        use.setAccessible(true);
        for (Block block : new Block[]{french, arch}) {
            String id = Registries.BLOCK.getId(block).toString();
            String[] remembered = block == french ? new String[]{"", "piece", "sill", "hinge", "corner"}
                    : new String[]{"", "piece", "sill"};
            for (String stale : remembered) {
                states.put(BlockPos.ORIGIN, block.getDefaultState());
                states.put(BlockPos.ORIGIN.up(), block.getDefaultState());
                ItemStack stick = Items.DEBUG_STICK.getDefaultStack();
                if (!stale.isEmpty()) stick.getOrCreateSubNbt("DebugProperty").putString(id, stale);
                use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, false, stick);
                require(stick.getOrCreateSubNbt("DebugProperty").getString(id).equals("glass"),
                        "Glass was not the first visible window control");
                world.modificationAllowed = false;
                var snapshot = Map.copyOf(states);
                use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                require(states.equals(snapshot), "Protected window was changed");
                world.modificationAllowed = true;
                use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                require(states.get(BlockPos.ORIGIN).get(WindowArchBlock.GLASS) == WindowArchBlock.Glass.TWO_WAY,
                        "First window control did not enable two-way glass");
                require(states.get(BlockPos.ORIGIN.up()).get(WindowArchBlock.GLASS) == WindowArchBlock.Glass.TWO_WAY,
                        "Glass control left the upper window behind");
                player.reverse = true;
                use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                require(states.get(BlockPos.ORIGIN.up()).get(WindowArchBlock.GLASS) == WindowArchBlock.Glass.NORMAL,
                        "Reverse failed to restore the complete window");
                player.reverse = false;
                use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                BlockState beforeFlip = states.get(BlockPos.ORIGIN);
                use.invoke(Items.DEBUG_STICK, player, beforeFlip, world, BlockPos.ORIGIN, true, stick);
                require(states.get(BlockPos.ORIGIN) == beforeFlip.with(WindowArchBlock.GLASS, WindowArchBlock.Glass.TWO_WAY_REVERSED),
                        "Changing the coated side must leave all other settings intact");
                use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                require(states.get(BlockPos.ORIGIN) == beforeFlip.with(WindowArchBlock.GLASS, WindowArchBlock.Glass.NORMAL),
                        "The third glass change must restore clear glass");
                if (block == french) {
                    use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, false, stick);
                    require(stick.getOrCreateSubNbt("DebugProperty").getString(id).equals("sill_side"),
                            "Sill side did not follow the glass control");
                    use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                    require(states.get(BlockPos.ORIGIN).get(WindowFrenchGeorgianBlock.SILL_SIDE)
                                    == WindowFrenchGeorgianBlock.SillSide.INWARD,
                            "The sill control did not select inward");
                    use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                    require(states.get(BlockPos.ORIGIN).get(WindowFrenchGeorgianBlock.SILL_SIDE)
                                    == WindowFrenchGeorgianBlock.SillSide.NONE,
                            "The existing sill-side control did not reach none after inward");
                } else {
                    use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, false, stick);
                    require(stick.getOrCreateSubNbt("DebugProperty").getString(id).equals("sill_enabled"),
                            "Arch sill visibility did not follow the glass control");
                    use.invoke(Items.DEBUG_STICK, player, states.get(BlockPos.ORIGIN), world, BlockPos.ORIGIN, true, stick);
                    require(!states.get(BlockPos.ORIGIN).get(WindowArchBlock.SILL_ENABLED),
                            "Arch sill control did not disable the sill");
                }
            }
        }
        ItemStack ordinaryStick = Items.DEBUG_STICK.getDefaultStack();
        BlockState ordinary = Blocks.OAK_STAIRS.getDefaultState();
        states.put(BlockPos.ORIGIN, ordinary);
        use.invoke(Items.DEBUG_STICK, player, ordinary, world, BlockPos.ORIGIN, false, ordinaryStick);
        require(ordinaryStick.getOrCreateSubNbt("DebugProperty").getString("minecraft:oak_stairs")
                        .equals(ordinary.getBlock().getStateManager().getProperties().iterator().next().getName()),
                "An unrelated block's debug controls changed");
        System.out.println("ERYDON_WINDOW_DEBUG_CONTROLS_OK glass=first sillControls=second noSill=bothWindows staleInternal=reset unrelated=preserved");
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static final class Player extends ServerPlayerEntity {
        ServerWorld level;
        @Override public ServerWorld getServerWorld() { return level; }
        @Override public boolean canModifyBlocks() { return true; }
        private Player(MinecraftServer server, ServerWorld world, GameProfile profile) { super(server, world, profile); }
        @Override public boolean isCreativeLevelTwoOp() { return true; }
        boolean reverse;
        @Override public boolean shouldCancelInteraction() { return reverse; }
        @Override public void sendMessage(Text message, boolean overlay) { }
        @Override public void sendMessageToClient(Text message, boolean overlay) { }
    }
}
