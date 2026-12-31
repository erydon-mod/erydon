package com.oliver.erydon.command;

import com.oliver.erydon.block.AlcoveBlock;
import com.oliver.erydon.block.ArchLayerBlock;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import com.oliver.erydon.block.CeilingBlock;
import com.oliver.erydon.block.ChimneyBlock;
import com.oliver.erydon.block.ColumnBlock;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.block.CorniceBlock;
import com.oliver.erydon.block.CoverBlock;
import com.oliver.erydon.block.DiagonalWallBlock;
import com.oliver.erydon.block.DoubleCircularColumnBlock;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.LightBlock;
import com.oliver.erydon.block.LightPendantBlock;
import com.oliver.erydon.block.StairsSpiralLargeBlock;
import com.oliver.erydon.block.SurroundBlock;
import com.oliver.erydon.block.WallLightBlock;
import com.oliver.erydon.block.WindowArchBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
import com.oliver.erydon.block.WindowGothicBlock;
import net.minecraft.block.Block;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

import java.util.Locale;
import java.util.function.Predicate;

/** Select cluster owners by behaviour, independently of material, finish and registry aliases. */
enum RecalcType {
    ALL(block -> true),
    ALCOVES(block -> block instanceof AlcoveBlock),
    ARCHES(block -> block instanceof ArchRomanesqueBlock || block instanceof ArchLayerBlock),
    CEILINGS(block -> block instanceof CeilingBlock),
    CHIMNEYS(block -> block instanceof ChimneyBlock),
    COLUMNS(block -> block instanceof ColumnBlock || block instanceof DoubleCircularColumnBlock),
    CORNICES(block -> block instanceof CorniceBlock || block instanceof CorniceAssemblyBlock),
    COVERS(block -> block instanceof CoverBlock),
    EKTABRON(block -> block instanceof EktabronBlock),
    LIGHTS(block -> block instanceof LightPendantBlock || block instanceof LightBlock && !(block instanceof WallLightBlock)),
    SPIRAL_STAIRS(block -> block instanceof StairsSpiralLargeBlock),
    SURROUNDS(block -> block instanceof SurroundBlock),
    WALLS(block -> block instanceof DiagonalWallBlock),
    WINDOWS(block -> block instanceof WindowArchBlock || block instanceof WindowFrenchGeorgianBlock
            || block instanceof WindowGothicBlock);

    final String key = name().toLowerCase(Locale.ROOT);
    final Predicate<Block> filter;

    RecalcType(Predicate<Block> filter) {
        this.filter = filter;
    }

    MutableText label() {
        return Text.translatable("command.erydon.recalc.type." + key);
    }
}
