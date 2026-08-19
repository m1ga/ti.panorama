/**
 * ti.panorama
 *
 * Proxy for the panorama view. Property changes are forwarded to
 * TiPanoramaView through Titanium's set<Property>_: convention.
 */

#import "TiPanoramaViewProxy.h"
#import "TiBase.h"
#import "TiPanoramaView.h"
#import "TiUtils.h"

@implementation TiPanoramaViewProxy

- (NSString *)apiName
{
  return @"ti.panorama.View";
}

- (void)_initWithProperties:(NSDictionary *)properties
{
  [self initializeProperty:@"rotationMode" defaultValue:NUMINTEGER(TiPanoramaRotationModeTouch)];
  [self initializeProperty:@"fov" defaultValue:NUMFLOAT(TiPanoramaDefaultFov)];
  [super _initWithProperties:properties];
}

// The panorama fills its parent by default, matching the Android module's
// autoFillsWidth / autoFillsHeight layout params.
- (TiDimension)defaultAutoWidthBehavior:(id)unused
{
  return TiDimensionAutoFill;
}

- (TiDimension)defaultAutoHeightBehavior:(id)unused
{
  return TiDimensionAutoFill;
}

@end
