package com.oliver.erydon.client.model;

import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.render.model.json.Transformation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InventoryIconTest {
    @Test void slopeLayerUsesItsOwnViewAfterTheSlopeBake() {
        var stock = ErydonSlopeItemTransforms.forFamily(ErydonSlopeModelClassifier.Family.VERTICAL, ModelTransformation.NONE);
        var thin = InventoryIcon.fit("glacium_slope_vertical_layer", stock);
        assertNotSame(stock, thin);
        assertSame(stock.fixed, thin.fixed);
        assertTrue(thin.gui.translation.y > .4f);
        assertTrue(thin.gui.scale.x > InventoryIcon.fit("glacium_slope_vertical", stock).gui.scale.x);
    }

    @Test void onlyTheGuiSlotUsesTheCentredPose() {
        var stock = new Transformation(new Vector3f(30, 225, 0), new Vector3f(), new Vector3f(.625f));
        var model = new ModelTransformation(stock, stock, stock, stock, stock, stock, stock, stock);
        var layer = InventoryIcon.fit("glacium_ashlar_layer", model);
        var step = InventoryIcon.fit("glacium_ashlar_stairs_shallow_bottom", model);
        assertEquals(3.79f / 16, layer.gui.translation.y);
        assertEquals(4f / 16, step.gui.translation.y);
        assertEquals(.58f, step.gui.scale.x);
        assertSame(stock, step.firstPersonRightHand);
        assertSame(stock, layer.thirdPersonLeftHand);
        assertSame(stock, layer.ground);
        assertSame(stock, layer.fixed);
        assertEquals(0f, stock.translation.y);
        assertSame(model, InventoryIcon.fit("unmapped", model));
        assertSame(ModelTransformation.NONE, InventoryIcon.fit("glacium_ashlar_layer", ModelTransformation.NONE));
        assertSame(layer, InventoryIcon.fit("glacium_ashlar_layer", layer));
    }
}
