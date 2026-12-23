package me.htrmc.voxyseamfix;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class McCompat {
    private McCompat() {}

    private static final ClassLoader LOADER = McCompat.class.getClassLoader();
    private static final boolean MOJANG = exists("net.minecraft.client.Minecraft");

    public static Integer seaLevel() {
        try {
            Class<?> minecraft = cls(
                    "net.minecraft.client.Minecraft",
                    "net.minecraft.class_310"
            );
            Method getInstance = method(
                    minecraft,
                    name("getInstance", "method_1551")
            );
            Object client = getInstance.invoke(null);
            Object level = field(client, name("level", "field_1687"));
            if (level == null) {
                return null;
            }

            Method getSeaLevel = method(
                    level.getClass(),
                    name("getSeaLevel", "method_8615")
            );
            Object value = getSeaLevel.invoke(level);
            return value instanceof Number number ? number.intValue() : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            VoxySeamFix.warnOnce("sea-level", "Could not read the world's sea level", e);
            return null;
        }
    }

    public static boolean isLiquid(Object blockState) {
        if (blockState == null) {
            return false;
        }

        try {
            Method getBlock = method(
                    blockState.getClass(),
                    name("getBlock", "method_26204")
            );
            Object block = getBlock.invoke(blockState);
            if (block == null) {
                return false;
            }

            String liquidName = name(
                    "net.minecraft.world.level.block.LiquidBlock",
                    "net.minecraft.class_2404"
            );
            try {
                Class<?> liquidBlock = Class.forName(
                        liquidName,
                        false,
                        block.getClass().getClassLoader()
                );
                return liquidBlock.isInstance(block);
            } catch (ClassNotFoundException ignored) {
                for (Class<?> type = block.getClass(); type != null; type = type.getSuperclass()) {
                    if (type.getSimpleName().equals("LiquidBlock")
                            || type.getName().equals("net.minecraft.class_2404")) {
                        return true;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            VoxySeamFix.warnOnce("liquid-state", "Could not identify a liquid block state", e);
        }
        return false;
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = findField(owner.getClass(), name);
        return field.get(owner);
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                field.trySetAccessible();
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    private static Method method(Class<?> type, String name) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == 0) {
                    method.trySetAccessible();
                    return method;
                }
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    static String name(String mojang, String intermediary) {
        return MOJANG ? mojang : intermediary;
    }

    static Class<?> cls(String mojang, String intermediary) throws ClassNotFoundException {
        return Class.forName(name(mojang, intermediary), false, LOADER);
    }

    private static boolean exists(String name) {
        try {
            Class.forName(name, false, LOADER);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }
}
