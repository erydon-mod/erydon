package com.oliver.erydon.client.model;

import com.oliver.erydon.block.ColumnBlock;
import com.oliver.erydon.block.ColumnComponents;
import static com.oliver.erydon.block.ColumnComponents.Family.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ColumnBakedModelTest {
    @Test
    void squareAndGothicColumnsUseOneTurnEvenForOldSplitSettingsAndBareTops() {
        for (var family : java.util.List.of(SQUARE, GOTHIC))
            for (var part : ColumnBlock.ColumnPart.values())
                for (var style : ColumnBlock.CapitalStyle.values())
                    for (var capital : ColumnBlock.Orientation.values())
                        for (var base : ColumnBlock.Orientation.values()) {
                            var expected = capital == ColumnBlock.Orientation.STRAIGHT && base == capital
                                    ? ColumnBlock.Orientation.STRAIGHT : ColumnBlock.Orientation.DIAGONAL;
                            assertEquals(expected, ColumnComponents.orientationForPart(family, part, style, capital, base));
                        }
    }

    @Test
    void circularCapitalCanTurnWithoutTurningTheBaseOrShaft() {
        for (ColumnBlock.CapitalStyle style : new ColumnBlock.CapitalStyle[]{
                ColumnBlock.CapitalStyle.GEORGIAN, ColumnBlock.CapitalStyle.GUILLOCHE,
                ColumnBlock.CapitalStyle.NARROW}) {
            assertEquals(ColumnBlock.Orientation.DIAGONAL, ColumnComponents.orientationForPart(CIRCULAR,
                    ColumnBlock.ColumnPart.CAPITAL, style,
                    ColumnBlock.Orientation.DIAGONAL, ColumnBlock.Orientation.STRAIGHT));
            assertEquals(ColumnBlock.Orientation.STRAIGHT, ColumnComponents.orientationForPart(CIRCULAR,
                    ColumnBlock.ColumnPart.BASE, style,
                    ColumnBlock.Orientation.DIAGONAL, ColumnBlock.Orientation.STRAIGHT));
            assertEquals(ColumnBlock.Orientation.STRAIGHT, ColumnComponents.orientationForPart(CIRCULAR,
                    ColumnBlock.ColumnPart.PILLAR, style,
                    ColumnBlock.Orientation.DIAGONAL, ColumnBlock.Orientation.DIAGONAL));
        }
    }

    @Test
    void circularBaseTurnsIndependentlyAndBareShaftStaysStraight() {
        for (ColumnBlock.ColumnPart part : new ColumnBlock.ColumnPart[]{
                ColumnBlock.ColumnPart.PLINTH, ColumnBlock.ColumnPart.BASE}) {
            assertEquals(ColumnBlock.Orientation.DIAGONAL, ColumnComponents.orientationForPart(CIRCULAR,
                    part, ColumnBlock.CapitalStyle.GUILLOCHE,
                    ColumnBlock.Orientation.STRAIGHT, ColumnBlock.Orientation.DIAGONAL));
        }
        assertEquals(ColumnBlock.Orientation.STRAIGHT, ColumnComponents.orientationForPart(CIRCULAR,
                ColumnBlock.ColumnPart.CAPITAL, ColumnBlock.CapitalStyle.NONE,
                ColumnBlock.Orientation.DIAGONAL, ColumnBlock.Orientation.DIAGONAL));
        assertEquals(ColumnBlock.Orientation.STRAIGHT, ColumnComponents.orientationForPart(CIRCULAR,
                ColumnBlock.ColumnPart.CAPITAL, ColumnBlock.CapitalStyle.NONE,
                ColumnBlock.Orientation.DIAGONAL, ColumnBlock.Orientation.STRAIGHT));
    }

    @Test
    void noCapitalReusesTheShaftModelForBothColumnShapes() {
        assertEquals("pillar",
                ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.NONE, SQUARE));
        assertEquals("pillar",
                ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.NONE, CIRCULAR));
    }

    @Test
    void existingCapitalModelsRemainSelected() {
        assertEquals("capital",
                ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.GEORGIAN, SQUARE));
        assertEquals("capital_guilloche",
                ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.GUILLOCHE, CIRCULAR));
        assertEquals("capital_narrow",
                ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.NARROW, CIRCULAR));
        assertEquals("capital",
                ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.NARROW, SQUARE));
    }

    @Test
    void gothicNoCapitalReusesItsExistingShaftAndByzantineKeepsTheGothicFallback() {
        assertEquals("pillar", ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.NONE, GOTHIC));
        assertEquals("capital", ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.GEORGIAN, GOTHIC));
        assertEquals("capital", ColumnComponents.capitalSuffix(ColumnBlock.CapitalStyle.GUILLOCHE, GOTHIC));
        assertEquals("guilloche", ColumnBlock.CapitalStyle.GUILLOCHE.asString());
    }
}
