package com.oliver.erydon.client.pom;

import net.irisshaders.iris.shaderpack.option.ShaderPackOptions;

/** In-memory Iris options only; never reads a shader ZIP or a saved options file. */
public final class HighPolishShaderOptions {
    public static String resourcePackMode(ShaderPackOptions options) {
        try {
            if (options == null || !options.getOptionSet().getStringOptions().containsKey("RP_MODE")) return null;
            return options.getOptionValues().getStringValueOrDefault("RP_MODE");
        } catch (LinkageError | RuntimeException unavailableOptionsApi) {
            return null;
        }
    }

    private HighPolishShaderOptions() { }
}
