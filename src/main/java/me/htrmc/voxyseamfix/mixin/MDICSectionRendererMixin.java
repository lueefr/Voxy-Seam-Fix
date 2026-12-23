package me.htrmc.voxyseamfix.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "me.cortex.voxy.client.core.rendering.section.backend.mdic.MDICSectionRenderer")
public abstract class MDICSectionRendererMixin {
    @Unique
    private void voxyseamfix$rendererMarker() {}
}
