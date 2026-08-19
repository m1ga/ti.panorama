/**
 * ti.panorama
 *
 * TiUIView implementation backing ti.panorama's view proxy. Hosts a SceneKit
 * view that renders the panorama on the inside of a sphere, translates
 * Titanium properties into renderer state and loads the panorama image off
 * the UI thread.
 */

#import "TiUIView.h"

// Values for the "rotationMode" property. TOUCH and GYRO are bit flags,
// so BOTH == TOUCH | GYRO. Must stay in sync with the Android module.
typedef NS_OPTIONS(NSInteger, TiPanoramaRotationMode) {
  TiPanoramaRotationModeTouch = 1 << 0,
  TiPanoramaRotationModeGyro = 1 << 1,
};

extern const CGFloat TiPanoramaDefaultFov;

@interface TiPanoramaView : TiUIView {
}

@end
