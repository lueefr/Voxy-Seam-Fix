package me.htrmc.voxyseamfix;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ShaderPatcher {
    private ShaderPatcher() {}

    private static final Set<String> WARNED = new HashSet<>();

    private static final Pattern CAMERA_FIELD = Pattern.compile(
            "(?m)^([ \\t]*vec3\\s+cameraSubPos\\s*;)"
    );
    private static final Pattern MODEL_FUNCTION = Pattern.compile(
            "(?s)bool\\s+modelIsShaded\\s*\\(\\s*BlockModel\\s+model\\s*\\)"
                    + "\\s*\\{\\s*return\\s*\\(\\s*\\(\\s*model\\.flagsA\\s*\\)"
                    + "\\s*&\\s*8u\\s*\\)\\s*!=\\s*0\\s*;\\s*\\}"
    );
    private static final Pattern QUAD_START = Pattern.compile(
            "(?m)^([ \\t]*)vec3\\s+quadStart\\s*=\\s*extractPos\\(rawQuad\\)\\s*;"
    );
    private static final Pattern DEPTH_OFFSET = Pattern.compile(
            "(?m)^([ \\t]*)float\\s+depthOffset\\s*=\\s*extractFaceIndentation\\(faceData\\)\\s*;"
    );
    private static final Pattern BASE_POINT = Pattern.compile(
            "(?m)^([ \\t]*)quad\\.basePoint\\s*=\\s*\\(quadStart\\s*\\*\\s*lodScale\\)"
                    + "\\s*\\+\\s*vec3\\(baseSection\\s*<<\\s*5\\)\\s*;"
    );
    private static final Pattern BLOCK_MODEL = Pattern.compile(
            "(?s)struct\\s+BlockModel\\s*\\{([^}]*)}"
    );
    private static final Pattern DECLARATION = Pattern.compile(
            "\\b([A-Za-z][A-Za-z0-9]*)\\s+([A-Za-z_][A-Za-z0-9_]*)"
                    + "\\s*(?:\\[\\s*(\\d+)\\s*])?\\s*;"
    );

    private record Layout(int alignment, int size) {}

    public static String patch(String id, String source) {
        if (source == null || !VoxySeamFix.config().enabled) {
            return source;
        }
        if (source.contains("voxyseamfix_fluidSurfaceY")) {
            return source;
        }

        Long modelOffset = blockModelFlagsOffset(source);
        Long fluidOffset = fluidSurfaceOffset(source);
        VoxySeamFix.setShaderOffsets(modelOffset, fluidOffset);

        Matcher camera = CAMERA_FIELD.matcher(source);
        boolean hasCamera = camera.find();
        if (hasCamera) {
            String field = camera.group(1);
            int fieldName = field.indexOf("vec3");
            String indent = fieldName < 0 ? "    " : field.substring(0, fieldName);
            String replacement = field + "\n" + indent + "float voxyseamfix_fluidSurfaceY;";
            source = camera.replaceFirst(Matcher.quoteReplacement(replacement));
        }

        Matcher model = MODEL_FUNCTION.matcher(source);
        boolean hasModel = model.find();
        if (hasModel) {
            String helper = "\n\nbool voxyseamfix_modelIsFluid(BlockModel model) {\n"
                    + "    return ((model.flagsA)&16u) != 0;\n}";
            source = model.replaceFirst(Matcher.quoteReplacement(model.group() + helper));
        }

        Matcher quadStart = QUAD_START.matcher(source);
        Matcher depthOffset = DEPTH_OFFSET.matcher(source);
        Matcher basePoint = BASE_POINT.matcher(source);
        boolean hasQuad = quadStart.find() && depthOffset.find() && basePoint.find();

        if (hasQuad && hasCamera && hasModel) {
            quadStart = QUAD_START.matcher(source);
            String startIndent = quadStart.find() ? quadStart.group(1) : "    ";
            String startReplacement = startIndent + "vec3 voxyseamfix_rawPos = extractPos(rawQuad);\n"
                    + startIndent + "vec3 quadStart = voxyseamfix_rawPos;\n"
                    + startIndent + "float voxyseamfix_indentation = extractFaceIndentation(faceData);";
            source = QUAD_START.matcher(source).replaceFirst(
                    Matcher.quoteReplacement(startReplacement)
            );

            Matcher depth = DEPTH_OFFSET.matcher(source);
            if (depth.find()) {
                String indent = depth.group(1);
                String replacement = indent
                        + "float depthOffset = voxyseamfix_indentation/lodScale;";
                source = depth.replaceFirst(Matcher.quoteReplacement(replacement));
            }

            Matcher base = BASE_POINT.matcher(source);
            if (base.find()) {
                String indent = base.group(1);
                String replacement = base.group()
                        + "\n" + indent + "if (face == 1u && voxyseamfix_modelIsFluid(model)) {"
                        + "\n" + indent + "    float voxyseamfix_voxelTop = (voxyseamfix_rawPos.y + 1.0)*lodScale + float(baseSection.y<<5);"
                        + "\n" + indent + "    if (voxyseamfix_voxelTop >= voxyseamfix_fluidSurfaceY && voxyseamfix_voxelTop - lodScale < voxyseamfix_fluidSurfaceY) {"
                        + "\n" + indent + "        quad.basePoint.y = voxyseamfix_fluidSurfaceY - voxyseamfix_indentation;"
                        + "\n" + indent + "    }"
                        + "\n" + indent + "}";
                source = base.replaceFirst(Matcher.quoteReplacement(replacement));
                VoxySeamFix.LOGGER.info(
                        "voxy-seam-fix: installed fluid surface patch in {} (model offset {}, uniform offset {})",
                        id,
                        VoxySeamFix.BLOCK_MODEL_FLAGS_OFFSET,
                        VoxySeamFix.SCENE_UNIFORM_FLUID_SURFACE_OFFSET
                );
            }
        } else if (source.contains("void setupQuad(")) {
            warnOnce(
                    "partial",
                    id + " does not expose the expected BlockModel/setupQuad/uniform structure; this shader was left unchanged."
            );
        }
        return source;
    }

    private static Long blockModelFlagsOffset(String source) {
        Matcher struct = BLOCK_MODEL.matcher(source);
        if (!struct.find()) {
            return null;
        }
        return fieldOffset(struct.group(1), "flagsA", false);
    }

    private static Long fluidSurfaceOffset(String source) {
        Matcher camera = CAMERA_FIELD.matcher(source);
        if (!camera.find()) {
            return null;
        }
        int fieldStart = camera.start();
        int blockStart = source.lastIndexOf('{', fieldStart);
        if (blockStart < 0) {
            return null;
        }

        String declarations = source.substring(blockStart + 1, fieldStart);
        Long cameraEnd = layoutOffset(declarations, null, true);
        return cameraEnd == null ? null : cameraEnd + 12L;
    }

    private static Long fieldOffset(String declarations, String fieldName, boolean std140) {
        return layoutOffset(declarations, fieldName, std140);
    }

    private static Long layoutOffset(String declarations, String fieldName, boolean std140) {
        String cleaned = declarations
                .replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//.*$", "");
        Matcher fields = DECLARATION.matcher(cleaned);
        long offset = 0;

        while (fields.find()) {
            String type = fields.group(1);
            String name = fields.group(2);
            String countText = fields.group(3);
            Layout layout = layout(type, std140);
            if (layout == null) {
                return null;
            }

            boolean array = countText != null;
            int alignment = layout.alignment();
            int size = layout.size();
            if (array) {
                int count;
                try {
                    count = Integer.parseInt(countText);
                } catch (NumberFormatException ignored) {
                    return null;
                }
                int arrayAlignment = std140 ? Math.max(16, alignment) : alignment;
                int stride = align(size, arrayAlignment);
                alignment = arrayAlignment;
                size = stride * count;
            }

            offset = align(offset, alignment);
            if (fieldName != null && name.equals(fieldName)) {
                return offset;
            }
            offset += size;
        }
        return fieldName == null ? offset : null;
    }

    private static Layout layout(String type, boolean std140) {
        return switch (type) {
            case "float", "int", "uint", "bool" -> new Layout(4, 4);
            case "vec2", "ivec2", "uvec2" -> new Layout(8, 8);
            case "vec3", "ivec3", "uvec3" -> new Layout(16, 12);
            case "vec4", "ivec4", "uvec4" -> new Layout(16, 16);
            case "mat2" -> std140 ? new Layout(16, 32) : new Layout(8, 16);
            case "mat3" -> new Layout(16, 48);
            case "mat4" -> new Layout(16, 64);
            default -> null;
        };
    }

    private static int align(int value, int alignment) {
        return ((value + alignment - 1) / alignment) * alignment;
    }

    private static long align(long value, int alignment) {
        return ((value + alignment - 1) / alignment) * alignment;
    }

    private static void warnOnce(String key, String message) {
        if (WARNED.add(key)) {
            VoxySeamFix.LOGGER.warn("voxy-seam-fix: {}", message);
        }
    }
}
