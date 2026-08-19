# ti.panorama

A Titanium SDK module (Android & iOS) that displays 360° equirectangular
panorama images. The image is rendered on the inside of a sphere (OpenGL
ES 2.0 on Android, SceneKit on iOS), and the user can look around via touch
drag, device motion (gyro), or both — selectable through the view's
`rotationMode` property. Pinch-to-zoom adjusts the field of view in touch
mode.

## Quick example

```js
import Panorama from 'ti.panorama';

const win = Ti.UI.createWindow({ backgroundColor: 'black' });
const view = Panorama.createView({
    image: '/panorama.jpg',                     // equirectangular (2:1) image
    rotationMode: Panorama.ROTATION_MODE_BOTH,  // or ROTATION_MODE_TOUCH / ROTATION_MODE_GYRO
    fov: 75
});
win.add(view);
win.open();
```

See [documentation/index.md](documentation/index.md) for the full API
(properties, constants, events) and [example/app.js](example/app.js) for a
runnable test harness with a rotation-mode switcher.

## Building

```sh
ti build -p android --build-only   # any OS
ti build -p ios --build-only       # macOS with Xcode only
```

The packaged module zips end up in `android/dist/` and `iphone/dist/`. Copy
them into your app's root folder (they are extracted automatically at build
time) or into `~/.titanium` to install them globally, then register the
module in `tiapp.xml`:

```xml
<modules>
    <module platform="android">ti.panorama</module>
    <module platform="iphone">ti.panorama</module>
</modules>
```

## Testing the example

`ti build -p android` (or `-p ios`) inside this project runs
`example/app.js` as a test harness app, using the bundled
`example/panorama.jpg`. Gyro rotation needs a real device — most Android
emulators report no rotation vector sensor, and the iOS simulator has no
motion hardware at all.
