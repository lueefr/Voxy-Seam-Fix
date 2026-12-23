package me.htrmc.voxyseamfix;

import net.fabricmc.api.ClientModInitializer;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class VoxySeamFix implements ClientModInitializer {
    public static final String MOD_ID = "voxy-seam-fix";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static volatile long BLOCK_MODEL_FLAGS_OFFSET = 4 * 6;
    public static final int FLUID_MODEL_FLAG = 16;
    public static volatile long SCENE_UNIFORM_FLUID_SURFACE_OFFSET = 92;

    private static SeamFixConfig config;
    private static volatile boolean warnedModelLayout;
    private static volatile boolean warnedRendererLayout;
    private static volatile boolean warnedSeaLevel;
    private static volatile boolean warnedLiquidState;

    @Override
    public void onInitializeClient() {
        config = SeamFixConfig.loadOrCreate();
    }

    public static SeamFixConfig config() {
        if (config == null) {
            config = SeamFixConfig.loadOrCreate();
        }
        return config;
    }

    public static void setShaderOffsets(Long modelFlagsOffset, Long fluidSurfaceOffset) {
        if (modelFlagsOffset != null && modelFlagsOffset >= 0) {
            BLOCK_MODEL_FLAGS_OFFSET = modelFlagsOffset;
        }
        if (fluidSurfaceOffset != null && fluidSurfaceOffset >= 0) {
            SCENE_UNIFORM_FLUID_SURFACE_OFFSET = fluidSurfaceOffset;
        }
    }

    public static float relativeFluidSurfaceY(int baseSectionY) {
        if (!config().enabled) {
            return Float.NaN;
        }

        Integer seaLevel = McCompat.seaLevel();
        if (seaLevel == null) {
            return Float.NaN;
        }

        int override = config().fluidSurfaceY;
        int surface = override >= 0 ? override : seaLevel;
        return surface - (float) (baseSectionY << 5);
    }

    public static void markFluidModel(Object blockState, Object bakeResult) {
        if (bakeResult == null || !McCompat.isLiquid(blockState)) {
            return;
        }

        try {
            long address = modelAddress(bakeResult);
            if (address == 0L) {
                warnOnce(
                        "model-layout",
                        "The Voxy model result layout is unknown; fluid model tagging was skipped",
                        null
                );
                return;
            }

            long flags = address + BLOCK_MODEL_FLAGS_OFFSET;
            MemoryUtil.memPutInt(
                    flags,
                    MemoryUtil.memGetInt(flags) | FLUID_MODEL_FLAG
            );
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("model-access", "Could not tag a Voxy fluid model", e);
        }
    }

    public static void uploadFluidSurface(Object renderer, Object viewport) {
        if (!config().enabled || renderer == null || viewport == null) {
            return;
        }

        try {
            Integer sectionY = sectionY(viewport);
            if (sectionY == null) {
                warnOnce(
                        "renderer-section",
                        "The Voxy viewport no longer exposes its section Y coordinate",
                        null
                );
                return;
            }

            float surfaceY = relativeFluidSurfaceY(sectionY);
            if (!Float.isFinite(surfaceY)) {
                return;
            }

            Object uniform = readField(renderer, "uniform");
            if (uniform == null) {
                throw new NoSuchFieldException(renderer.getClass().getName() + ".uniform");
            }

            ClassLoader loader = renderer.getClass().getClassLoader();
            Class<?> streamClass = Class.forName(
                    "me.cortex.voxy.client.core.rendering.util.UploadStream",
                    true,
                    loader
            );
            Object stream = readStaticField(streamClass, "INSTANCE");
            if (stream == null) {
                throw new NoSuchFieldException(streamClass.getName() + ".INSTANCE");
            }

            Method upload = findUploadMethod(streamClass, uniform);
            if (upload == null) {
                throw new NoSuchMethodException(streamClass.getName() + ".upload(buffer, offset, size)");
            }

            Object pointer = upload.invoke(
                    stream,
                    uniform,
                    numericValue(upload.getParameterTypes()[1], SCENE_UNIFORM_FLUID_SURFACE_OFFSET),
                    numericValue(upload.getParameterTypes()[2], 4)
            );
            if (!(pointer instanceof Number number)) {
                throw new IllegalStateException("Voxy UploadStream.upload did not return a pointer");
            }

            MemoryUtil.memPutFloat(number.longValue(), surfaceY);
            Method commit = findNoArgsMethod(streamClass, "commit");
            if (commit == null) {
                throw new NoSuchMethodException(streamClass.getName() + ".commit()");
            }
            commit.invoke(stream);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(
                    "renderer-layout",
                    "The Voxy renderer/upload API is not compatible with the fluid-surface hook",
                    e
            );
        }
    }

    private static long modelAddress(Object bakeResult) throws ReflectiveOperationException {
        Object model = readField(bakeResult, "model");
        if (model != null) {
            Long address = longField(model, "address");
            if (address != null) {
                return address;
            }
        }

        for (Field field : fields(bakeResult.getClass())) {
            if (field.getType().isPrimitive()) {
                continue;
            }
            field.trySetAccessible();
            Object value = field.get(bakeResult);
            if (value == null) {
                continue;
            }
            Long address = longField(value, "address");
            if (address != null) {
                return address;
            }
        }
        return 0L;
    }

    private static Integer sectionY(Object viewport) throws ReflectiveOperationException {
        Object section = readField(viewport, "section");
        if (section != null) {
            Integer y = intField(section, "y");
            if (y != null) {
                return y;
            }
        }

        Integer directY = intField(viewport, "y");
        if (directY != null) {
            return directY;
        }

        for (Field field : fields(viewport.getClass())) {
            if (field.getType().isPrimitive()) {
                continue;
            }
            field.trySetAccessible();
            Object value = field.get(viewport);
            if (value != null) {
                Integer y = intField(value, "y");
                if (y != null) {
                    return y;
                }
            }
        }
        return null;
    }

    private static Object readField(Object owner, String name) throws ReflectiveOperationException {
        Field field = findField(owner.getClass(), name);
        return field == null ? null : field.get(owner);
    }

    private static Object readStaticField(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = findField(owner, name);
        return field == null ? null : field.get(null);
    }

    private static Long longField(Object owner, String name) throws ReflectiveOperationException {
        Field field = findField(owner.getClass(), name);
        if (field == null) {
            return null;
        }
        Object value = field.get(owner);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Integer intField(Object owner, String name) throws ReflectiveOperationException {
        Field field = findField(owner.getClass(), name);
        if (field == null) {
            return null;
        }
        Object value = field.get(owner);
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                field.trySetAccessible();
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    private static Field[] fields(Class<?> type) {
        List<Field> result = new ArrayList<>();
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            result.addAll(Arrays.asList(current.getDeclaredFields()));
        }
        return result.toArray(Field[]::new);
    }

    private static Method findUploadMethod(Class<?> type, Object buffer) {
        for (Method method : type.getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!method.getName().equals("upload") || parameters.length != 3) {
                continue;
            }
            if (parameters[0].isInstance(buffer)
                    && isNumeric(parameters[1])
                    && isNumeric(parameters[2])) {
                method.trySetAccessible();
                return method;
            }
        }
        for (Method method : type.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!method.getName().equals("upload") || parameters.length != 3) {
                continue;
            }
            if (parameters[0].isInstance(buffer)
                    && isNumeric(parameters[1])
                    && isNumeric(parameters[2])) {
                method.trySetAccessible();
                return method;
            }
        }
        return null;
    }

    private static Method findNoArgsMethod(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == 0) {
                    method.trySetAccessible();
                    return method;
                }
            }
        }
        return null;
    }

    private static boolean isNumeric(Class<?> type) {
        return type == long.class || type == Long.class
                || type == int.class || type == Integer.class;
    }

    private static Object numericValue(Class<?> type, long value) {
        return type == int.class || type == Integer.class ? (int) value : value;
    }

    public static void warnOnce(String key, String message, Throwable cause) {
        if ("model-layout".equals(key) || "model-access".equals(key)) {
            if (warnedModelLayout) {
                return;
            }
            warnedModelLayout = true;
        } else if ("sea-level".equals(key)) {
            if (warnedSeaLevel) {
                return;
            }
            warnedSeaLevel = true;
        } else if ("liquid-state".equals(key)) {
            if (warnedLiquidState) {
                return;
            }
            warnedLiquidState = true;
        } else if (key.startsWith("renderer")) {
            if (warnedRendererLayout) {
                return;
            }
            warnedRendererLayout = true;
        }

        if (cause == null) {
            LOGGER.warn("voxy-seam-fix: {}", message);
        } else {
            LOGGER.warn("voxy-seam-fix: {}", message, cause);
        }
    }
}
