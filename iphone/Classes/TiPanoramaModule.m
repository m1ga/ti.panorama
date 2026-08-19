/**
 * ti.panorama
 *
 * Displays an equirectangular (360°) panorama image inside a view and lets
 * the user look around via touch drag and/or the device's motion sensors.
 */

#import "TiPanoramaModule.h"
#import "TiBase.h"
#import "TiHost.h"
#import "TiPanoramaView.h"
#import "TiUtils.h"

@implementation TiPanoramaModule

#pragma mark Internal

// This is generated for your module, please do not change it
- (id)moduleGUID
{
  return @"dc0eeea7-7859-4713-9a60-e19c59d446ae";
}

// This is generated for your module, please do not change it
- (NSString *)moduleId
{
  return @"ti.panorama";
}

#pragma mark Constants

// Values for the panorama view's "rotationMode" property.
// TOUCH and GYRO are bit flags, so BOTH == TOUCH | GYRO.
MAKE_SYSTEM_PROP(ROTATION_MODE_TOUCH, TiPanoramaRotationModeTouch);
MAKE_SYSTEM_PROP(ROTATION_MODE_GYRO, TiPanoramaRotationModeGyro);
MAKE_SYSTEM_PROP(ROTATION_MODE_BOTH, TiPanoramaRotationModeTouch | TiPanoramaRotationModeGyro);

@end
