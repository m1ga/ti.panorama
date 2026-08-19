# AGENTS.md — ti.panorama

Guidance for AI agents (and humans) working on this repository.

## What this is

A Titanium SDK native module, `ti.panorama`, implemented twice with an
identical public JavaScript API:

- `android/` — Java, OpenGL ES 2.0, rotation vector sensor
- `iphone/` — Objective-C, SceneKit, CoreMotion

`documentation/index.md` is the single source of truth for the public API.
`example/app.js` is a cross-platform test harness used by both platforms.

## Platform parity is mandatory

**Every new feature must be implemented on both platforms before it is
considered done.** That means for any new or changed property, constant,
event, method, default value, clamp range, or observable behavior:

1. Implement it in `android/src/ti/panorama/`.
2. Implement it in `iphone/Classes/`.
3. Document it once in `documentation/index.md` (add a platform note only if
   behavior genuinely cannot match).
4. Exercise it in `example/app.js` if it is user-visible.

Constants must keep the same numeric values on both platforms — the
`ROTATION_MODE_*` values are bit flags (`TOUCH = 1`, `GYRO = 2`,
`BOTH = TOUCH | GYRO = 3`), defined in `PanoramaGLView.java` (Android) and
`TiPanoramaView.h` (iOS). Clamp ranges must also stay in sync: fov 30–110
(default 75), pitch ±89.

If a platform-specific limitation makes exact parity impossible, degrade
gracefully (warn and fall back, as gyro mode does on devices without motion
sensors) and record the difference in the "Behavior notes" section of
`documentation/index.md`.

### File correspondence

| Concern | Android | iOS |
| --- | --- | --- |
| Module + constants | `android/src/ti/panorama/TiPanoramaModule.java` | `iphone/Classes/TiPanoramaModule.h/.m` |
| View proxy (defaults, fill sizing) | `android/src/ti/panorama/ViewProxy.java` | `iphone/Classes/TiPanoramaViewProxy.h/.m` |
| Property handling, image loading, events | `android/src/ti/panorama/PanoramaView.java` | `iphone/Classes/TiPanoramaView.m` |
| Input (drag/pinch/gyro) | `android/src/ti/panorama/PanoramaGLView.java` | `iphone/Classes/TiPanoramaView.m` |
| Rendering (sphere, camera, texture) | `android/src/ti/panorama/SphereRenderer.java` | `iphone/Classes/TiPanoramaView.m` |

## Building

Building requires the Titanium CLI (`npm i -g titanium`) and the Titanium
SDK version listed in the manifests (currently 13.4.0.GA: `ti sdk install
13.4.0.GA`).

### Android

```sh
ti build -p android --build-only
```

Works on Linux/macOS/Windows with an Android SDK installed. The packaged
module zip lands in `android/dist/`.

### iOS

```sh
ti build -p ios --build-only
```

**macOS with Xcode only — do not attempt this on Linux.** On other platforms,
author/modify the sources only; the module zip (built into `iphone/dist/`)
must be produced on a Mac. There is deliberately no committed Xcode scheme;
`xcodebuild` auto-generates one from the `TiPanorama` target.

iOS naming constraints (breaking any of these breaks the build):

- `iphone/manifest` `name: TiPanorama` must match `TiPanorama.xcodeproj`
  and its target name (the build runs `xcodebuild -scheme TiPanorama`).
- `PRODUCT_NAME` stays `ti.panorama` (produces `libti.panorama.a`).
- New source files must be added to `iphone/TiPanorama.xcodeproj/project.pbxproj`
  (file reference, group, and Headers/Sources build phases).
- The Titanium SDK version used by Xcode is pinned in
  `iphone/titanium.xcconfig` (`TITANIUM_SDK_VERSION`); keep it in step with
  the `minsdk` values in both manifests.
- Frameworks needed at app link time are declared in
  `iphone/module.xcconfig` (`OTHER_LDFLAGS`), currently SceneKit,
  CoreMotion and Metal.

### Versioning

Bump `version:` in `android/manifest` and `iphone/manifest` together — the
two platforms of one release must carry the same version number.

## Testing

`ti build -p android` / `ti build -p ios` inside this project runs
`example/app.js` as a harness app with the bundled `example/panorama.jpg`
and a rotation-mode switcher. Verify all three modes after touching input or
rendering code:

- **touch**: drag looks around, pinch zooms (fov clamps at 30/110)
- **gyro**: moving the device looks around, horizon stays level
- **both**: gyro drives the view, drag adds an offset on top

Gyro needs real hardware: most Android emulators have no rotation vector
sensor and the iOS simulator has no motion hardware. Also confirm the `load`
event fires, `error` fires with a `message` for a bad image path, and
changing `image` / `rotationMode` at runtime works.
