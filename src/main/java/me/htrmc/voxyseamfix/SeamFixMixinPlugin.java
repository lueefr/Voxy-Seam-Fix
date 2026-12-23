package me.htrmc.voxyseamfix;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public class SeamFixMixinPlugin implements IMixinConfigPlugin {
    private static final String MODEL_FACTORY =
            "me.cortex.voxy.client.core.model.ModelFactory";
    private static final String SECTION_RENDERER =
            "me.cortex.voxy.client.core.rendering.section.backend.mdic.MDICSectionRenderer";
    private static final String SHADER_LOADER =
            "me.cortex.voxy.client.core.gl.shader.ShaderLoader";

    private static final String HOOK_OWNER = "me/htrmc/voxyseamfix/VoxySeamFix";
    private static final String SHADER_OWNER = "me/htrmc/voxyseamfix/ShaderPatcher";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".ModelFactoryMixin")) {
            return MODEL_FACTORY.equals(targetClassName) && classExists(targetClassName);
        }
        if (mixinClassName.endsWith(".MDICSectionRendererMixin")) {
            return SECTION_RENDERER.equals(targetClassName) && classExists(targetClassName);
        }
        if (mixinClassName.endsWith(".ShaderLoaderMixin")) {
            return SHADER_LOADER.equals(targetClassName) && classExists(targetClassName);
        }
        return false;
    }

    private static boolean classExists(String className) {
        String resource = className.replace('.', '/') + ".class";
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        ClassLoader own = SeamFixMixinPlugin.class.getClassLoader();

        if (hasResource(context, resource) || hasResource(own, resource)) {
            return true;
        }

        try {
            Class.forName(className, false, context != null ? context : own);
            return true;
        } catch (ClassNotFoundException | LinkageError | RuntimeException ignored) {
            try {
                Class.forName(className, false, own);
                return true;
            } catch (ClassNotFoundException | LinkageError | RuntimeException ignoredAgain) {
                return false;
            }
        }
    }

    private static boolean hasResource(ClassLoader loader, String resource) {
        return loader != null && loader.getResource(resource) != null;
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
    public void preApply(String targetClassName, ClassNode targetClass,
                         String mixinClassName, IMixinInfo mixinInfo) {
        if (MODEL_FACTORY.equals(targetClassName)) {
            patchModelFactory(targetClass);
        } else if (SECTION_RENDERER.equals(targetClassName)) {
            patchSectionRenderer(targetClass);
        } else if (SHADER_LOADER.equals(targetClassName)) {
            patchShaderLoader(targetClass);
        }
    }

    private static void patchModelFactory(ClassNode targetClass) {
        int patchedMethods = 0;
        for (MethodNode method : targetClass.methods) {
            Type[] arguments = Type.getArgumentTypes(method.desc);
            Type result = Type.getReturnType(method.desc);
            if ((result.getSort() != Type.OBJECT && result.getSort() != Type.ARRAY)
                    || !isModelBakeMethod(method, arguments)) {
                continue;
            }

            int stateSlot = findBlockStateSlot(method, arguments);
            if (stateSlot < 0) {
                continue;
            }

            boolean patched = false;
            for (AbstractInsnNode instruction = method.instructions.getFirst();
                 instruction != null; ) {
                AbstractInsnNode next = instruction.getNext();
                if (instruction.getOpcode() == Opcodes.ARETURN) {
                    InsnList hook = new InsnList();
                    hook.add(new InsnNode(Opcodes.DUP));
                    hook.add(new VarInsnNode(Opcodes.ALOAD, stateSlot));
                    hook.add(new InsnNode(Opcodes.SWAP));
                    hook.add(new MethodInsnNode(
                            Opcodes.INVOKESTATIC,
                            HOOK_OWNER,
                            "markFluidModel",
                            "(Ljava/lang/Object;Ljava/lang/Object;)V",
                            false
                    ));
                    method.instructions.insertBefore(instruction, hook);
                    patched = true;
                }
                instruction = next;
            }

            if (patched) {
                method.maxStack = Math.max(method.maxStack, 3);
                patchedMethods++;
            }
        }

        if (patchedMethods == 0) {
            VoxySeamFix.LOGGER.warn(
                    "Voxy Seam Fix: no compatible processTextureBakeResult method was found in {}",
                    targetClass.name
            );
        } else {
            VoxySeamFix.LOGGER.info(
                    "Voxy Seam Fix: installed fluid-model hooks in {} ModelFactory method(s)",
                    patchedMethods
            );
        }
    }

    private static boolean isModelBakeMethod(MethodNode method, Type[] arguments) {
        if (method.name.equals("processTextureBakeResult")) {
            return true;
        }

        boolean hasBlockState = false;
        boolean hasId = false;
        boolean hasTextureArray = false;
        for (Type argument : arguments) {
            if (argument.getSort() == Type.OBJECT) {
                String name = argument.getClassName();
                hasBlockState |= name.endsWith(".BlockState")
                        || name.equals("net.minecraft.class_2680");
            } else if (argument.getSort() == Type.INT) {
                hasId = true;
            } else if (argument.getSort() == Type.ARRAY) {
                hasTextureArray = true;
            }
        }
        boolean positionalState = arguments.length > 1
                && arguments[0].getSort() == Type.INT
                && arguments[1].getSort() == Type.OBJECT;
        return (hasBlockState || positionalState) && hasId && hasTextureArray;
    }

    private static int findBlockStateSlot(MethodNode method, Type[] arguments) {
        int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;

        for (Type argument : arguments) {
            if (argument.getSort() == Type.OBJECT) {
                String name = argument.getClassName();
                if (name.endsWith(".BlockState")
                        || name.equals("net.minecraft.class_2680")) {
                    return slot;
                }
            }
            slot += argument.getSize();
        }

        // The BlockState is the second argument in the Voxy model-baking pipeline.
        if (arguments.length > 1
                && (arguments[1].getSort() == Type.OBJECT
                || arguments[1].getSort() == Type.ARRAY)) {
            int secondSlot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            return secondSlot + arguments[0].getSize();
        }
        return -1;
    }

    private static void patchSectionRenderer(ClassNode targetClass) {
        int patchedMethods = 0;
        for (MethodNode method : targetClass.methods) {
            if (Type.getReturnType(method.desc).getSort() != Type.VOID
                    || (method.access & Opcodes.ACC_STATIC) != 0) {
                continue;
            }

            Type[] arguments = Type.getArgumentTypes(method.desc);
            boolean uniformMethod = method.name.equals("uploadUniformBuffer")
                    || method.name.toLowerCase(java.util.Locale.ROOT).contains("uniform");
            if (!uniformMethod || findViewportSlot(method, arguments) < 0) {
                continue;
            }
            int viewportSlot = findViewportSlot(method, arguments);
            if (viewportSlot < 0) {
                continue;
            }

            boolean patched = false;
            for (AbstractInsnNode instruction = method.instructions.getFirst();
                 instruction != null; ) {
                AbstractInsnNode next = instruction.getNext();
                if (instruction.getOpcode() == Opcodes.RETURN) {
                    InsnList hook = new InsnList();
                    hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    hook.add(new VarInsnNode(Opcodes.ALOAD, viewportSlot));
                    hook.add(new MethodInsnNode(
                            Opcodes.INVOKESTATIC,
                            HOOK_OWNER,
                            "uploadFluidSurface",
                            "(Ljava/lang/Object;Ljava/lang/Object;)V",
                            false
                    ));
                    method.instructions.insertBefore(instruction, hook);
                    patched = true;
                }
                instruction = next;
            }

            if (patched) {
                method.maxStack = Math.max(method.maxStack, 2);
                patchedMethods++;
            }
        }

        if (patchedMethods == 0) {
            VoxySeamFix.LOGGER.warn(
                    "Voxy Seam Fix: no compatible uploadUniformBuffer method was found in {}",
                    targetClass.name
            );
        } else {
            VoxySeamFix.LOGGER.info(
                    "Voxy Seam Fix: installed fluid-surface upload hooks in {} renderer method(s)",
                    patchedMethods
            );
        }
    }

    private static int findViewportSlot(MethodNode method, Type[] arguments) {
        int slot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        int fallback = -1;
        for (Type argument : arguments) {
            if (argument.getSort() == Type.OBJECT) {
                String name = argument.getClassName();
                if (name.endsWith("Viewport")) {
                    return slot;
                }
                if (fallback < 0) {
                    fallback = slot;
                }
            }
            slot += argument.getSize();
        }
        return fallback;
    }

    private static void patchShaderLoader(ClassNode targetClass) {
        int patchedMethods = 0;
        for (MethodNode method : targetClass.methods) {
            if (!Type.getReturnType(method.desc).equals(Type.getType(String.class))) {
                continue;
            }

            Type[] arguments = Type.getArgumentTypes(method.desc);
            if (arguments.length == 0 || !arguments[0].equals(Type.getType(String.class))) {
                continue;
            }

            int idSlot = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            int resultSlot = method.maxLocals++;

            for (AbstractInsnNode instruction = method.instructions.getFirst();
                 instruction != null; ) {
                AbstractInsnNode next = instruction.getNext();
                if (instruction.getOpcode() == Opcodes.ARETURN) {
                    InsnList hook = new InsnList();
                    hook.add(new VarInsnNode(Opcodes.ASTORE, resultSlot));
                    hook.add(new VarInsnNode(Opcodes.ALOAD, idSlot));
                    hook.add(new VarInsnNode(Opcodes.ALOAD, resultSlot));
                    hook.add(new MethodInsnNode(
                            Opcodes.INVOKESTATIC,
                            SHADER_OWNER,
                            "patch",
                            "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                            false
                    ));
                    method.instructions.insertBefore(instruction, hook);
                    patchedMethods++;
                }
                instruction = next;
            }

            method.maxStack = Math.max(method.maxStack, 2);
        }

        if (patchedMethods == 0) {
            VoxySeamFix.LOGGER.warn(
                    "Voxy Seam Fix: no compatible parse(String) shader method was found in {}",
                    targetClass.name
            );
        } else {
            VoxySeamFix.LOGGER.info(
                    "Voxy Seam Fix: installed shader patch hooks in {} method(s)",
                    patchedMethods
            );
        }
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass,
                          String mixinClassName, IMixinInfo mixinInfo) {}
}
