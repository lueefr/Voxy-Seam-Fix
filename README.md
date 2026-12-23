# Voxy Seam Fix

A client-side Fabric mod that pins Voxy's distant fluid surfaces to one height, removing stepped water seams between LOD rings.

## Compatibility

- Minecraft **1.21.1**
- Fabric Loader **0.19.2 or newer**
- Java **21 or newer**
- A Fabric 1.21.1-compatible Voxy build, loaded directly or through a compatibility layer such as Roxy

There is **no compile-time Voxy dependency and no pinned Voxy version**. The mod discovers Voxy's model, renderer, upload, and shader hooks at runtime. It supports Voxy builds that retain the relevant model-baking, MDIC renderer, uniform-upload, and shader pipeline, regardless of their Voxy version string.

The hooks are matched by class/method structure rather than comparing Voxy versions. If a future Voxy release redesigns one of these internal systems, the affected hook is skipped or logged instead of making the mod depend on an arbitrary minimum/maximum version. A new internal pipeline may still require a compatibility update; no addon can guarantee compatibility with an unknown breaking rewrite of another mod's private internals.

## Installation

1. Install Fabric Loader 0.19.2 or newer for Minecraft 1.21.1.
2. Install a Voxy build that has been ported to Fabric 1.21.1. When using [Roxy](https://github.com/Rasa-Novum/Roxy), follow its own installation instructions and place Voxy wherever that Roxy release requires it.
3. Put the Voxy Seam Fix JAR in the top-level `mods/` directory.

The mod does not declare Voxy as a hard Fabric dependency. This allows compatibility loaders to expose Voxy dynamically and prevents Fabric's dependency resolver from rejecting the addon before those loaders initialize.

## Configuration

After the first launch, edit `config/voxy-seam-fix.json`:

```json
{
  "fluidSurfaceY": -1,
  "enabled": true
}
```

- `enabled`: enables or disables the fix.
- `fluidSurfaceY`: set a fixed world Y coordinate for the fluid surface. A value of `-1` uses the world's sea level.

## Build

Requires JDK 21.

```bash
./gradlew build
```

The remapped mod JAR is generated in `build/libs/`.

The GitHub Actions workflow builds the JAR on every push, pull request to `master`, and manual run. Each successful run uploads the compiled JAR as a downloadable artifact. Pushing a tag beginning with `v` also attaches the JAR to a GitHub Release.

## Runtime compatibility model

Voxy's classes are referenced by string targets only. The mixin plugin inspects the actual class bytecode and inserts hooks into compatible methods. The model hook finds the `BlockState` argument and captures returned model buffers without depending on a particular `processTextureBakeResult` parameter count. The renderer and shader hooks are likewise instrumented at runtime. Voxy objects are accessed reflectively, so Voxy is not needed on the Seam Fix compilation classpath and is never bundled in the output JAR.
