package me.htrmc.voxyseamfix.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "me.cortex.voxy.client.core.model.ModelFactory")
public abstract class ModelFactoryMixin {
    @Unique
    private void voxyseamfix$modelFactoryMarker() {}
}
