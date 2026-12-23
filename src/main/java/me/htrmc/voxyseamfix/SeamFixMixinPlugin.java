package me.htrmc.voxyseamfix;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.VersionParsingException;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public class SeamFixMixinPlugin implements IMixinConfigPlugin {
    private static final String MIN_VOXY_VERSION = "0.2.7-alpha";
    private static final String LAYER_ARG_VERSION = "0.2.14-alpha";

    private static boolean voxyAtLeast(String version) {
        try {
            return FabricLoader.getInstance().getModContainer("voxy").map(container -> {
                try {
                    return container.getMetadata().getVersion()
                            .compareTo(SemanticVersion.parse(version)) >= 0;
                } catch (VersionParsingException e) {
                    throw new IllegalStateException(e);
                }
            }).orElse(false);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!voxyAtLeast(MIN_VOXY_VERSION)) {
            return false;
        }

        if (mixinClassName.endsWith(".ModelFactoryMixin")) {
            return voxyAtLeast(LAYER_ARG_VERSION);
        }
        if (mixinClassName.endsWith(".LegacyModelFactoryMixin")) {
            return !voxyAtLeast(LAYER_ARG_VERSION);
        }
        return true;
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
