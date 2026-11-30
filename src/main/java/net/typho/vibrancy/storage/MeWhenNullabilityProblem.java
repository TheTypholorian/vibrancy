package net.typho.vibrancy.storage;

import net.minecraft.client.renderer.MultiBufferSource;

public class MeWhenNullabilityProblem extends MultiBufferSource.BufferSource {
    protected MeWhenNullabilityProblem() {
        super(null, null);
    }
}
