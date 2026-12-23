# Voxy Seam Fix

A client-side Fabric mod that pins Voxy's distant fluid surfaces to one height, removing the stepped water seams between LOD rings.

## Compatibility

- Minecraft **1.21.1**
- Fabric Loader **0.19.2 or newer**
- Java **21 or newer**
- **Roxy for Fabric 1.21.1**
- Voxy **0.2.16-beta + 1.21.11**, loaded through Roxy

Voxy does not provide a native 1.21.1 Fabric build. On this Minecraft version, Roxy loads the official Voxy 0.2.16-beta JAR through its compatibility layer.

## Installation

1. Install Fabric Loader 0.19.2 or newer for Minecraft 1.21.1.
2. Install the Fabric 1.21.1 build of [Roxy](https://github.com/Rasa-Novum/Roxy), together with the dependencies listed by Roxy (including Fabric API and Sodium).
3. Put the official [Voxy 0.2.16-beta for 1.21.11](https://modrinth.com/mod/voxy/version/H3w2nVdU) JAR in `mods/roxy/`, **not** in the top-level `mods/` directory. Follow Roxy's installation instructions.
4. Put the Voxy Seam Fix JAR in the top-level `mods/` directory.

The mod intentionally does not declare Voxy as a hard Fabric dependency. This is required because Roxy registers Voxy dynamically; a hard `depends: voxy` entry can make Fabric Loader reject the addon before Roxy has a chance to register it.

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

## Notes

The Voxy dependency is compile-only: Voxy is neither bundled into this project nor included in the output JAR. The mixin plugin selects the appropriate Voxy model factory signature and skips Voxy mixins when a supported Voxy version is not available.
