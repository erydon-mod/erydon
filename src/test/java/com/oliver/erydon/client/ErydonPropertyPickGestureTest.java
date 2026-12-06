package com.oliver.erydon.client;

import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ErydonPropertyPickGestureTest {
    @Test
    void onlyACtrlCPressStartsAConfiguredPick() {
        assertTrue(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_C, GLFW.GLFW_PRESS, GLFW.GLFW_MOD_CONTROL));
        assertFalse(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_PRESS, GLFW.GLFW_MOD_CONTROL));
        assertFalse(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_RELEASE, 0));
        assertFalse(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_C, GLFW.GLFW_PRESS, 0));
        assertFalse(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_C, GLFW.GLFW_REPEAT, GLFW.GLFW_MOD_CONTROL));
        assertFalse(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_C, GLFW.GLFW_RELEASE, GLFW.GLFW_MOD_CONTROL));
        for (int modifier : new int[]{ GLFW.GLFW_MOD_SHIFT, GLFW.GLFW_MOD_ALT, GLFW.GLFW_MOD_SUPER }) {
            assertFalse(ErydonPropertyPickGesture.isCopyPress(GLFW.GLFW_KEY_C, GLFW.GLFW_PRESS, GLFW.GLFW_MOD_CONTROL | modifier));
        }
    }
}
