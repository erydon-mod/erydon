package com.oliver.erydon.axiom;

import com.moulberry.axiom.AxiomClient;
import com.moulberry.axiom.clipboard.Clipboard;
import com.moulberry.axiom.clipboard.Placement;
import com.moulberry.axiom.clipboard.SelectionBuffer;
import com.moulberry.axiom.render.regions.ChunkedBlockRegion;
import com.moulberry.axiom.world_modification.Dispatcher;
import com.oliver.erydon.compat.AuthoredRegionUndoProbe;
import com.oliver.daedalon.block.FountainBasinPartBlock;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.client.MinecraftClient;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Drives the installed editor in a disposable integrated world. The reload pass starts a new JVM. */
public final class AxiomRegistryAudit implements ClientModInitializer {
    private static final BlockRotation TURN = BlockRotation.CLOCKWISE_90;
    private static final boolean RELOAD = Boolean.getBoolean("erydon.axiomAudit.reload");
    private static final boolean UNDO_ONLY = Boolean.getBoolean("erydon.axiomAudit.undoOnly");
    private static final BlockState MARKER = Blocks.SEA_LANTERN.getDefaultState();
    private static final BlockState ORIGINAL = Blocks.OBSIDIAN.getDefaultState();
    private enum Phase { START, SYNC, COPY, PLAIN_PASTE, ROTATE, BEFORE_PASTE, PASTE, REQUEST_UNDO, UNDO, REQUEST_REDO, REDO, RECALC, FILL_UNDO, SAVE, REOPEN, END }

    private RegistryCases cases;
    private AuditAssemblies assemblies;
    private final Map<BlockPos, BlockState> source = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> plain = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> pasted = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> prior = new LinkedHashMap<>();
    private final List<String> failures = new ArrayList<>();
    private final Map<String,Integer> checks = new LinkedHashMap<>();
    private BlockPos marker, target, copyOffset;
    private SelectionBuffer.AABB selection;
    private CompletableFuture<SelectionBuffer.CopyResult> copy;
    private CompletableFuture<?> serverWork;
    private CompletableFuture<String> serverEditCheck;
    private String waitingForCell;
    private Phase phase = Phase.START;
    private long since = System.nanoTime();
    private int historyBefore, historyAfter, ticks, nextTick;
    private Path output;

    @Override public void onInitializeClient() {
        if (System.getProperty("erydon.axiomAudit.world") != null) {
            output = Path.of(System.getProperty("erydon.axiomAudit.output"));
            ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        }
    }

    private void tick(MinecraftClient client) {
        if (phase == Phase.END || client.player == null || client.world == null || client.getServer() == null) return;
        try {
            if (client.currentScreen != null && client.currentScreen.shouldPause() &&
                    "Axiom Catalogue Audit".equals(client.getServer().getSaveProperties().getLevelName()))
                client.setScreen(null);
            if (++ticks < nextTick) return;
            if (phase != Phase.START && System.nanoTime() - since > 240_000_000_000L) {
                throw new IllegalStateException("Timed out in " + phase
                        + (waitingForCell == null ? "" : " while waiting for " + waitingForCell));
            }
            if (serverWork != null) {
                if (!serverWork.isDone()) return;
                serverWork.join();
                serverWork = null;
            }
            switch (phase) {
                case START -> start(client);
                case REOPEN -> {
                    server(client, world -> {
                        verifyManifest(world);
                        assemblies.verify(world, this::destination, TURN, this::issue);
                        assemblies.verify(world, this::plainDestination, BlockRotation.NONE, this::issue);
                    });
                    advance(Phase.END);
                    serverWork.whenComplete((unused, error) -> client.execute(() -> finish(client, error)));
                }
                case SYNC -> {
                    if (client.world.getBlockState(marker) != MARKER ||
                            client.world.getBlockState(destination(marker)) != ORIGINAL) return;
                    if (!source.entrySet().stream().allMatch(entry ->
                            client.world.getBlockState(entry.getKey()) == entry.getValue())) {
                        if (System.nanoTime() - since < 15_000_000_000L) return;
                        source.forEach((p,s) -> equal("client-sync", p, s, client.world.getBlockState(p)));
                    }
                    ErydonPickChecks.verifyClient(client.world, assemblies, this::issue);
                    copy = selection.callCopy(false, false);
                    advance(Phase.COPY);
                }
                case COPY -> {
                    if (!copy.isDone()) return;
                    var result = copy.join();
                    copyOffset = result.realOffset();
                    source.forEach((p,s) -> {
                        equal("copy", p, s, get(result.chunkedBlockRegion(), p.add(copyOffset)));
                        plain.put(plainDestination(p), s);
                    });
                    Clipboard.INSTANCE.setClipboard(result.chunkedBlockRegion(), result.blockEntities(), List.of(),
                            "ERYDON + Daedalon catalogue", 0, false);
                    place(selection.center().add(48,0,48), "Catalogue paste");
                    advance(Phase.PLAIN_PASTE);
                }
                case PLAIN_PASTE -> {
                    if (!editsSynced(client, plain)) return;
                    server(client, world -> {
                        plain.forEach((p,s) -> equal("plain-paste", p, s, world.getBlockState(p)));
                        assemblies.verify(world, this::plainDestination, BlockRotation.NONE, this::issue);
                    });
                    advance(Phase.ROTATE);
                }
                case ROTATE -> {
                    checks.put("capital-axis-turns-and-flips",CapitalClipboardChecks.check(assemblies,this::issue));
                    Clipboard.INSTANCE.rotate(Direction.Axis.Y, -1);
                    var rotated = Clipboard.INSTANCE.getClipboard();
                    for (var entry : source.entrySet()) {
                        var p = entry.getKey();
                        var s = entry.getValue();
                        var local = p.add(copyOffset).rotate(TURN);
                        var actual = get(rotated.blockRegion(), local);
                        if (cases.samples.containsKey(p)) {
                            for (String error : RegistryCases.rotationErrors(s, actual))
                                fail("quarter-turn", p, s, error);
                            count("quarter-turn");
                        }
                        if (actual != null) pasted.put(target.add(local), actual);
                        else fail("rotated clipboard", p, s, "missing");
                    }
                    // A four-turn identity is an additional check after the independent one-turn geometry oracle.
                    var roundTrip = rotated.blockRegion();
                    for (int i = 0; i < 3; i++) roundTrip = roundTrip.rotate(Direction.Axis.Y, -1);
                    for (var entry : source.entrySet())
                        equal("four-turn", entry.getKey(), entry.getValue(), get(roundTrip, entry.getKey().add(copyOffset)));
                    server(client, world -> {
                        for (var p : pasted.keySet()) prior.put(p, world.getBlockState(p));
                        var evidence = new ArrayList<String>();
                        for (int i=0; i<8; i++) {
                            var p=destination(assemblies.authored.add(i,0,0));
                            evidence.add(p.toShortString() + "\t" + prior.get(p));
                            for (var direction : Direction.values())
                                evidence.add("\t" + direction + "\t" + world.getBlockState(p.offset(direction)));
                        }
                        try { Files.write(output.resolve("prior-authored-neighbours.tsv"), evidence); }
                        catch (IOException ex) { throw new IllegalStateException(ex); }
                    });
                    advance(Phase.BEFORE_PASTE);
                }
                case BEFORE_PASTE -> {
                    boolean agrees = prior.entrySet().stream().allMatch(entry ->
                            client.world.getBlockState(entry.getKey()) == entry.getValue());
                    if (!agrees && System.nanoTime() - since < 3_000_000_000L) return;
                    prior.forEach((p,s) -> equal("before-paste-server-client", p, s, client.world.getBlockState(p)));
                    historyBefore = Dispatcher.getHistoryPosition(false);
                    place(target, "Catalogue quarter turn");
                    advance(Phase.PASTE);
                }
                case PASTE -> {
                    historyAfter = Dispatcher.getHistoryPosition(false);
                    if (historyAfter == historyBefore || !editsSynced(client, pasted)) return;
                    server(client, world -> inspect(world, "paste"));
                    advance(Phase.REQUEST_UNDO);
                }
                case REQUEST_UNDO -> {
                    advance(Phase.UNDO);
                    Dispatcher.setHistoryPosition(historyBefore);
                    System.out.println("AXIOM_REGISTRY_HISTORY before=" + historyBefore + " pasted=" + historyAfter +
                            " afterUndo=" + Dispatcher.getHistoryPosition(false));
                }
                case UNDO -> {
                    if (Dispatcher.getHistoryPosition(false) != historyBefore || !editsSynced(client, prior)) return;
                    server(client, world -> {
                        for (var p : pasted.keySet()) equal("undo", p, prior.get(p), world.getBlockState(p));
                        assemblies.verifyUndo(world, this::destination, this::issue);
                    });
                    advance(Phase.REQUEST_REDO);
                }
                case REQUEST_REDO -> {
                    advance(Phase.REDO);
                    Dispatcher.setHistoryPosition(historyAfter);
                }
                case REDO -> {
                    if (Dispatcher.getHistoryPosition(false) != historyAfter || !editsSynced(client, pasted)) return;
                    server(client, world -> {
                        inspect(world, "redo");
                        var server = world.getServer();
                        int result = server.getCommandManager().executeWithPrefix(server.getCommandSource()
                                        .withWorld(world).withPosition(Vec3d.ofCenter(destination(assemblies.column))),
                                "erydon recalc radius 3");
                        if (result <= 0) issue("recalc command returned " + result);
                    });
                    advance(Phase.RECALC);
                    nextTick = ticks + 50;
                }
                case RECALC -> {
                    server(client, world -> assemblies.verify(world, this::destination, TURN, this::issue));
                    advance(Phase.FILL_UNDO);
                }
                case FILL_UNDO -> {
                    if (UNDO_ONLY) {
                        if (AxiomClient.serverConfig == null) return;
                        var origin = client.player.getBlockPos().up(4);
                        advance(Phase.END);
                        AuthoredRegionUndoProbe.start(client, origin).whenComplete((unused, error) -> client.execute(() -> {
                            if (error == null) count("selection fill/undo authored settings");
                            finish(client, error);
                        }));
                        return;
                    }
                    serverWork = AuthoredRegionUndoProbe.start(client, assemblies.authored)
                            .handle((unused, error) -> {
                                if (error != null) issue("selection fill/undo " + error);
                                else count("selection fill/undo authored settings");
                                return null;
                            });
                    advance(Phase.SAVE);
                }
                case SAVE -> {
                    server(client, world -> {
                        writeManifest(world);
                        world.getServer().save(false, true, true);
                    });
                    advance(Phase.END);
                    serverWork.whenComplete((unused, error) -> client.execute(() -> finish(client, error)));
                }
                default -> { }
            }
        } catch (Throwable ex) { finish(client, ex); }
    }

    private void start(MinecraftClient client) throws IOException {
        MinecraftServer server = client.getServer();
        String wanted = System.getProperty("erydon.axiomAudit.world");
        if (!"Axiom Catalogue Audit".equals(wanted) || !wanted.equals(server.getSaveProperties().getLevelName())) {
            throw new IllegalStateException("Audit requires the disposable world named Axiom Catalogue Audit");
        }
        client.options.pauseOnLostFocus = false;
        Files.createDirectories(output);
        if (UNDO_ONLY) {
            advance(Phase.FILL_UNDO);
            return;
        }
        cases = new RegistryCases();
        source.putAll(cases.samples);
        int top = RegistryCases.MIN.getY() + (cases.samples.size() - 1) / (RegistryCases.WIDTH * RegistryCases.WIDTH);
        assemblies = new AuditAssemblies(top + 14);
        source.putAll(assemblies.states);
        marker = new BlockPos(33, top + 21, 33);
        source.put(marker, MARKER);
        selection = new SelectionBuffer.AABB(RegistryCases.MIN, new BlockPos(34, marker.getY(), 34));
        copyOffset = selection.center().multiply(-1);
        target = selection.center().add(64, 0, 0);
        var idLines = new ArrayList<String>();
        idLines.add("registry_id\timplementation\tsamples");
        cases.ids.forEach((id,n) -> idLines.add(id + "\t" +
                net.minecraft.registry.Registries.BLOCK.get(id).getClass().getName() + "\t" + n));
        Files.write(output.resolve("registrations.tsv"), idLines);
        if (RELOAD) {
            advance(Phase.REOPEN);
            nextTick = ticks + 40;
            return;
        }
        var user = client.player.getUuid();
        server(client, world -> {
            var player = server.getPlayerManager().getPlayer(user);
            player.changeGameMode(GameMode.CREATIVE);
            player.getAbilities().flying = true;
            player.sendAbilitiesUpdate();
            player.teleport(world, 51, marker.getY() + 4, 40, 0, -80);
            world.getGameRules().get(GameRules.RANDOM_TICK_SPEED).set(0, server);
            for (var entry : source.entrySet()) {
                raw(world, entry.getKey(), entry.getValue());
                raw(world, destination(entry.getKey()), Blocks.AIR.getDefaultState());
                raw(world, plainDestination(entry.getKey()), Blocks.AIR.getDefaultState());
            }
            assemblies.seed(world, this::issue);
            checks.put("Daedalon-ordinary-and-configured-pick", DaedalonPickChecks.verify(world, cases, assemblies, this::issue));
            checks.put("erydon-pick", ErydonPickChecks.verify(world, cases, assemblies, this::issue));
            raw(world, destination(marker), ORIGINAL);
            raw(world, plainDestination(marker), ORIGINAL);
            assemblies.seedPrior(world, this::destination);
        });
        advance(Phase.SYNC);
        nextTick = ticks + 40;
    }

    /** Section writes keep intentionally isolated catalogue states intact while generating ordinary chunk updates. */
    static void raw(ServerWorld world, BlockPos pos, BlockState state) {
        var chunk = world.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        var section = chunk.getSection(world.getSectionIndex(pos.getY()));
        if (section.setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state) != state) {
            chunk.removeBlockEntity(pos);
            chunk.setNeedsSaving(true);
            world.getChunkManager().markForUpdate(pos);
        }
    }

    private void inspect(ServerWorld world, String operation) {
        pasted.forEach((p,s) -> equal(operation, p, s, world.getBlockState(p)));
        assemblies.verify(world, this::destination, TURN, this::issue);
    }

    private BlockPos destination(BlockPos p) { return target.add(p.add(copyOffset).rotate(TURN)); }
    private BlockPos plainDestination(BlockPos p) { return p.add(48,0,48); }

    private static void place(BlockPos origin, String name) {
        var object = Clipboard.INSTANCE.getClipboard();
        Placement.INSTANCE.startPlacement(origin, object.blockRegion(), object.blockEntities(), object.entities(), false, name);
        if (!Placement.INSTANCE.isPlacing()) throw new IllegalStateException("Axiom refused placement");
        // The fixture seeds expected positions relative to the clipboard origin.
        Placement.INSTANCE.reposition = false;
        Placement.INSTANCE.pastePlacement();
    }

    private static BlockState get(ChunkedBlockRegion region, BlockPos pos) {
        return region.getBlockStateOrNull(pos.getX(), pos.getY(), pos.getZ());
    }

    private void server(MinecraftClient client, Consumer<ServerWorld> run) {
        var s = client.getServer();
        serverWork = s.submit(() -> run.accept(s.getOverworld()));
    }

    /** Axiom can publish history and sync individual chunks before a bulk edit finishes. */
    private boolean editsSynced(MinecraftClient client, Map<BlockPos, BlockState> expected) {
        String mismatch = firstEditMismatch(client.world, expected);
        if (mismatch != null) {
            waitingForCell = "client cell " + mismatch;
            return false;
        }
        if (serverEditCheck == null) {
            var server = client.getServer();
            serverEditCheck = server.submit(() -> firstEditMismatch(server.getOverworld(), expected));
        }
        if (!serverEditCheck.isDone()) {
            waitingForCell = "the server edit check";
            return false;
        }
        mismatch = serverEditCheck.join();
        serverEditCheck = null;
        waitingForCell = mismatch == null ? null : "server cell " + mismatch;
        return mismatch == null;
    }

    private static String firstEditMismatch(BlockView world, Map<BlockPos, BlockState> expected) {
        for (var entry : expected.entrySet()) {
            BlockState actual = world.getBlockState(entry.getKey());
            if (actual != entry.getValue()) {
                return entry.getKey().toShortString() + " expected " + entry.getValue() + " but found " + actual;
            }
        }
        return null;
    }

    private void advance(Phase value) {
        phase = value;
        since = System.nanoTime();
        System.out.println("AXIOM_REGISTRY_PHASE " + phase + " failures=" + failures.size());
    }

    private void writeManifest(ServerWorld world) {
        List<String> lines = new ArrayList<>();
        for (var sourcePos : source.keySet()) {
            var p = plainDestination(sourcePos);
            lines.add(p.getX() + "\t" + p.getY() + "\t" + p.getZ() + "\t" + world.getBlockState(p));
        }
        for (var p : pasted.keySet()) lines.add(p.getX() + "\t" + p.getY() + "\t" + p.getZ() + "\t" + world.getBlockState(p));
        try { Files.write(output.resolve("saved-states.tsv"), lines); }
        catch (IOException ex) { throw new IllegalStateException(ex); }
    }

    private void verifyManifest(ServerWorld world) {
        try {
            var orphans = new LinkedHashMap<BlockPos, BlockState>();
            cases.samples.forEach((p,s) -> {
                if (s.getBlock() instanceof FountainBasinPartBlock &&
                        s.get((BooleanProperty)s.getBlock().getStateManager().getProperty("louterion"))) {
                    orphans.put(plainDestination(p), s);
                    orphans.put(destination(p), s.rotate(TURN));
                }
            });
            if (orphans.size()!=4) issue("Expected four isolated Louterion helpers across both copies, got " + orphans.size());
            var entries = Files.readAllLines(output.resolve("saved-states.tsv"));
            if (entries.size() != source.size() * 2) issue("Reload manifest count " + entries.size() + " expected " + source.size()*2);
            for (var line : entries) {
                var fields = line.split("\t", 4);
                var p = new BlockPos(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
                var actual = world.getBlockState(p);
                count("reload");
                var orphan = orphans.get(p);
                if (orphan == null) {
                    if (!fields[3].equals(actual.toString())) issue("reload\t" + p.toShortString() + "\t" + fields[3] + "\t" + actual);
                    continue;
                }
                var water = Blocks.WATER.getDefaultState();
                boolean wet = orphan.get(FountainBasinPartBlock.WATERLOGGED);
                boolean valid = wet ? actual == water : actual == Blocks.AIR.getDefaultState();
                if (!wet && actual == water.with(FluidBlock.LEVEL,1)) {
                    for (var face : Direction.Type.HORIZONTAL) {
                        var adjacent = p.offset(face);
                        var priorPart = orphans.get(adjacent);
                        if (priorPart != null && priorPart.get(FountainBasinPartBlock.WATERLOGGED)
                                && world.getBlockState(adjacent) == water) valid = true;
                    }
                }
                if (!fields[3].equals(orphan.toString()) || FountainBasinPartBlock.resolveAnchorPos(world,p,orphan)!=null || !valid)
                    issue("orphan repair\t" + p.toShortString() + "\t" + fields[3] + "\t" + actual);
                else count("repaired synthetic Louterion orphan");
            }
        } catch (IOException ex) { throw new IllegalStateException(ex); }
    }

    private void equal(String op, BlockPos pos, BlockState expected, BlockState actual) {
        count(op);
        if (actual != expected) fail(op, pos, expected, String.valueOf(actual));
    }
    private void count(String op) { checks.merge(op, 1, Integer::sum); }
    private void fail(String op, BlockPos pos, BlockState expected, String detail) {
        issue(op + "\t" + pos.toShortString() + "\t" + expected + "\t" + detail);
    }
    private void issue(String message) { failures.add(message); }

    private void finish(MinecraftClient client, Throwable ex) {
        phase = Phase.END;
        if (ex != null) {
            ex.printStackTrace();
            issue("HARNESS ERROR " + ex);
        }
        try {
            Files.createDirectories(output);
            String label = RELOAD ? "reload" : UNDO_ONLY ? "undo" : "audit";
            Files.write(output.resolve(label + "-failures.tsv"), failures);
            String summary = "registry=" + (cases == null ? 0 : cases.ids.size()) + " families=" +
                    (cases == null ? 0 : cases.families.size()) + " states=" + source.size() + " checks=" + checks +
                    " failures=" + failures.size();
            Files.writeString(output.resolve(label + "-result.txt"), summary);
            System.out.println("AXIOM_REGISTRY_" + (failures.isEmpty() ? "PASS " : "FAIL ") + summary);
        } catch (IOException e) { e.printStackTrace(); }
        try {
            if (client.getServer() != null) client.getServer().stop(false);
            if (client.world != null) client.world.disconnect();
            client.disconnect();
        } catch (Throwable failure) {
            System.err.println("AXIOM_REGISTRY_SHUTDOWN_ERROR " + failure);
            failure.printStackTrace();
        } finally {
            client.scheduleStop();
        }
    }
}
