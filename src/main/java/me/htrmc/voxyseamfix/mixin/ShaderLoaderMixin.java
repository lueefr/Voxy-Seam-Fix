package me.htrmc.voxyseamfix.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "me.cortex.voxy.client.core.gl.shader.ShaderLoader")
public abstract class ShaderLoaderMixin {
    @Unique
    private void voxyseamfix$shaderLoaderMarker() {}
}
