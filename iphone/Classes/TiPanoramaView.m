/**
 * ti.panorama
 *
 * SceneKit-based renderer for the panorama view:
 *  - the equirectangular image is mapped onto the inside of a sphere with
 *    the camera fixed at the sphere's center
 *  - one-finger drag rotates the camera (yaw/pitch), pinch zooms the FOV
 *  - CoreMotion's device motion rotates the camera with device movement
 *
 * Both input sources can be active at the same time (TOUCH | GYRO); touch is
 * then applied as an offset on top of the sensor orientation. Orientation
 * state is split into a sensor part and a touch part so both compose: the
 * rendered direction is sensor + touch offset.
 */

#import "TiPanoramaView.h"
#import "TiUtils.h"
#import "TiViewProxy.h"

#import <CoreMotion/CoreMotion.h>
#import <Metal/Metal.h>
#import <SceneKit/SceneKit.h>

const CGFloat TiPanoramaDefaultFov = 75.0;

static const CGFloat kMinFov = 30.0;
static const CGFloat kMaxFov = 110.0;
static const CGFloat kMaxPitch = 89.0;
static const CGFloat kSphereRadius = 5.0;
static const NSUInteger kSphereSegments = 96;

static CGFloat TiPanoramaClamp(CGFloat value, CGFloat min, CGFloat max)
{
  return MAX(min, MIN(max, value));
}

// Panorama sources are often larger than the GPU allows; determine the
// maximum texture size once so oversized images can be scaled down.
static CGFloat TiPanoramaMaxTextureSize(void)
{
  static CGFloat maxSize = 4096.0;
  static dispatch_once_t onceToken;
  dispatch_once(&onceToken, ^{
    maxSize = 8192.0;
    if (@available(iOS 13.0, *)) {
      id<MTLDevice> device = MTLCreateSystemDefaultDevice();
      if (device != nil && [device supportsFamily:MTLGPUFamilyApple3]) {
        maxSize = 16384.0;
      }
    }
  });
  return maxSize;
}

@interface TiPanoramaView () <UIGestureRecognizerDelegate>
@end

@implementation TiPanoramaView {
  SCNView *_scnView;
  SCNNode *_cameraNode;
  SCNMaterial *_sphereMaterial;
  CMMotionManager *_motionManager;

  TiPanoramaRotationMode _rotationMode;
  BOOL _renderingPaused;
  BOOL _motionActive;

  CGFloat _touchYaw;
  CGFloat _touchPitch;
  CGFloat _sensorYaw;
  CGFloat _sensorPitch;
  CGFloat _fov;
  CGFloat _lastPinchScale;
}

- (instancetype)init
{
  if (self = [super init]) {
    _rotationMode = TiPanoramaRotationModeTouch;
    _fov = TiPanoramaDefaultFov;

    // Stop the motion sensor while the app is in the background, matching
    // the Android module's activity pause/resume handling.
    [[NSNotificationCenter defaultCenter] addObserver:self
                                             selector:@selector(appWillResignActive:)
                                                 name:UIApplicationWillResignActiveNotification
                                               object:nil];
    [[NSNotificationCenter defaultCenter] addObserver:self
                                             selector:@selector(appDidBecomeActive:)
                                                 name:UIApplicationDidBecomeActiveNotification
                                               object:nil];
  }
  return self;
}

- (void)dealloc
{
  [[NSNotificationCenter defaultCenter] removeObserver:self];
  if (_motionActive) {
    [_motionManager stopDeviceMotionUpdates];
    _motionActive = NO;
  }
}

#pragma mark Scene setup

- (SCNView *)panoView
{
  if (_scnView == nil) {
    _scnView = [[SCNView alloc] initWithFrame:self.bounds];
    _scnView.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    _scnView.backgroundColor = [UIColor blackColor];
    _scnView.preferredFramesPerSecond = 60;

    SCNScene *scene = [SCNScene scene];
    _scnView.scene = scene;

    SCNCamera *camera = [SCNCamera camera];
    camera.zNear = 0.1;
    camera.zFar = 20.0;
    camera.projectionDirection = SCNCameraProjectionDirectionVertical;
    camera.fieldOfView = _fov;
    _cameraNode = [SCNNode node];
    _cameraNode.camera = camera;
    _cameraNode.position = SCNVector3Make(0, 0, 0);
    [scene.rootNode addChildNode:_cameraNode];

    // Render the inside of the sphere (front faces culled) with the texture
    // mirrored horizontally so the image reads correctly, the equivalent of
    // the Android renderer's reversed U coordinate.
    SCNSphere *sphere = [SCNSphere sphereWithRadius:kSphereRadius];
    sphere.segmentCount = kSphereSegments;
    _sphereMaterial = [SCNMaterial material];
    _sphereMaterial.cullMode = SCNCullModeFront;
    _sphereMaterial.lightingModelName = SCNLightingModelConstant;
    _sphereMaterial.diffuse.contentsTransform = SCNMatrix4MakeScale(-1, 1, 1);
    _sphereMaterial.diffuse.wrapS = SCNWrapModeRepeat;
    _sphereMaterial.diffuse.wrapT = SCNWrapModeClamp;
    sphere.firstMaterial = _sphereMaterial;
    [scene.rootNode addChildNode:[SCNNode nodeWithGeometry:sphere]];

    UIPanGestureRecognizer *pan = [[UIPanGestureRecognizer alloc] initWithTarget:self
                                                                          action:@selector(handlePan:)];
    pan.maximumNumberOfTouches = 1;
    pan.delegate = self;
    [_scnView addGestureRecognizer:pan];

    UIPinchGestureRecognizer *pinch = [[UIPinchGestureRecognizer alloc] initWithTarget:self
                                                                                action:@selector(handlePinch:)];
    pinch.delegate = self;
    [_scnView addGestureRecognizer:pinch];

    [self addSubview:_scnView];
  }
  return _scnView;
}

- (void)frameSizeChanged:(CGRect)frame bounds:(CGRect)bounds
{
  [TiUtils setView:[self panoView] positionRect:bounds];
  [super frameSizeChanged:frame bounds:bounds];
}

// Drag and pinch may run at the same time, like the Android gesture handling.
- (BOOL)gestureRecognizer:(UIGestureRecognizer *)gestureRecognizer
    shouldRecognizeSimultaneouslyWithGestureRecognizer:(UIGestureRecognizer *)otherGestureRecognizer
{
  return YES;
}

#pragma mark Titanium properties

- (void)setImage_:(id)value
{
  if (value == nil) {
    return;
  }
  [self loadImage:value];
}

- (void)setRotationMode_:(id)value
{
  _rotationMode = [self parseRotationMode:value];
  if ((_rotationMode & TiPanoramaRotationModeGyro) == 0) {
    _sensorYaw = 0;
    _sensorPitch = 0;
    [self updateCamera];
  }
  if ((_rotationMode & TiPanoramaRotationModeGyro) != 0 && ![self.motionManager isDeviceMotionAvailable]) {
    NSLog(@"[WARN] TiPanorama: Gyro rotation requested, but this device reports no device motion support.");
  }
  [self updateMotionRegistration];
}

- (void)setFov_:(id)value
{
  _fov = TiPanoramaClamp([TiUtils floatValue:value def:TiPanoramaDefaultFov], kMinFov, kMaxFov);
  [self panoView];
  _cameraNode.camera.fieldOfView = _fov;
}

// Accepts the module's ROTATION_MODE_* constants as well as the strings
// "touch", "gyro" and "both".
- (TiPanoramaRotationMode)parseRotationMode:(id)value
{
  if ([value isKindOfClass:[NSString class]]) {
    NSString *mode = [[(NSString *)value stringByTrimmingCharactersInSet:
                                             [NSCharacterSet whitespaceAndNewlineCharacterSet]] lowercaseString];
    if ([mode isEqualToString:@"gyro"]) {
      return TiPanoramaRotationModeGyro;
    }
    if ([mode isEqualToString:@"both"]) {
      return TiPanoramaRotationModeTouch | TiPanoramaRotationModeGyro;
    }
    if ([mode isEqualToString:@"touch"]) {
      return TiPanoramaRotationModeTouch;
    }
    NSLog(@"[WARN] TiPanorama: Unknown rotationMode \"%@\", falling back to touch.", mode);
    return TiPanoramaRotationModeTouch;
  }
  return (TiPanoramaRotationMode)[TiUtils intValue:value def:TiPanoramaRotationModeTouch];
}

#pragma mark Image loading

// Decodes the panorama on a background queue. Supports the usual Titanium
// image sources: app-relative paths, files, blobs and URLs.
- (void)loadImage:(id)value
{
  static dispatch_queue_t loaderQueue;
  static dispatch_once_t onceToken;
  dispatch_once(&onceToken, ^{
    loaderQueue = dispatch_queue_create("ti.panorama.imageloader", DISPATCH_QUEUE_SERIAL);
  });

  TiViewProxy *viewProxy = (TiViewProxy *)self.proxy;
  dispatch_async(loaderQueue, ^{
    UIImage *image = [TiUtils image:value proxy:viewProxy];
    if (image == nil && [value isKindOfClass:[NSString class]]) {
      // [TiUtils image:] only resolves local and cached images; fetch
      // remote URLs directly, like the Android module does.
      NSURL *url = [TiUtils toURL:value proxy:viewProxy];
      if (url != nil) {
        NSData *data = [NSData dataWithContentsOfURL:url];
        if (data != nil) {
          image = [UIImage imageWithData:data];
        }
      }
    }
    if (image == nil) {
      [self fireError:@"Unable to decode panorama image."];
      return;
    }

    image = [self scaleImageIfNeeded:image];
    dispatch_async(dispatch_get_main_queue(), ^{
      [self panoView];
      self->_sphereMaterial.diffuse.contents = image;
      if ([self.proxy _hasListeners:@"load"]) {
        [self.proxy fireEvent:@"load" withObject:nil];
      }
    });
  });
}

// Scales the image down while keeping the 2:1 equirectangular aspect ratio
// when it exceeds the GPU's maximum texture size.
- (UIImage *)scaleImageIfNeeded:(UIImage *)image
{
  CGFloat maxTextureSize = TiPanoramaMaxTextureSize();
  CGFloat width = image.size.width * image.scale;
  CGFloat height = image.size.height * image.scale;
  if (width <= maxTextureSize && height <= maxTextureSize) {
    return image;
  }

  CGFloat scale = MIN(maxTextureSize / width, maxTextureSize / height);
  CGSize target = CGSizeMake(MAX(1.0, round(width * scale)), MAX(1.0, round(height * scale)));
  NSLog(@"[INFO] TiPanorama: Panorama image %dx%d exceeds the maximum texture size (%d), scaling to %dx%d.",
      (int)width, (int)height, (int)maxTextureSize, (int)target.width, (int)target.height);

  UIGraphicsImageRendererFormat *format = [UIGraphicsImageRendererFormat preferredFormat];
  format.scale = 1;
  UIGraphicsImageRenderer *renderer = [[UIGraphicsImageRenderer alloc] initWithSize:target format:format];
  return [renderer imageWithActions:^(UIGraphicsImageRendererContext *context) {
    [image drawInRect:CGRectMake(0, 0, target.width, target.height)];
  }];
}

- (void)fireError:(NSString *)message
{
  if ([self.proxy _hasListeners:@"error"]) {
    [self.proxy fireEvent:@"error"
               withObject:@{ @"message" : (message != nil) ? message : @"Unknown error" }];
  }
}

#pragma mark Touch rotation

// Drag moves the panorama with the finger, scaled so a full view height of
// drag equals one vertical field of view.
- (void)handlePan:(UIPanGestureRecognizer *)recognizer
{
  if ((_rotationMode & TiPanoramaRotationModeTouch) == 0) {
    return;
  }
  CGPoint translation = [recognizer translationInView:_scnView];
  [recognizer setTranslation:CGPointZero inView:_scnView];

  CGFloat degreesPerPixel = _fov / MAX(1.0, _scnView.bounds.size.height);
  _touchYaw += -translation.x * degreesPerPixel;
  _touchPitch = TiPanoramaClamp(_touchPitch + translation.y * degreesPerPixel, -kMaxPitch, kMaxPitch);
  [self updateCamera];
}

- (void)handlePinch:(UIPinchGestureRecognizer *)recognizer
{
  if ((_rotationMode & TiPanoramaRotationModeTouch) == 0) {
    return;
  }
  if (recognizer.state == UIGestureRecognizerStateBegan) {
    _lastPinchScale = recognizer.scale;
  } else if (recognizer.state == UIGestureRecognizerStateChanged && _lastPinchScale > 0) {
    CGFloat factor = recognizer.scale / _lastPinchScale;
    _lastPinchScale = recognizer.scale;
    if (factor > 0) {
      _fov = TiPanoramaClamp(_fov / factor, kMinFov, kMaxFov);
      _cameraNode.camera.fieldOfView = _fov;
    }
  }
}

#pragma mark Gyro rotation

- (CMMotionManager *)motionManager
{
  if (_motionManager == nil) {
    _motionManager = [[CMMotionManager alloc] init];
    _motionManager.deviceMotionUpdateInterval = 1.0 / 60.0;
  }
  return _motionManager;
}

- (void)didMoveToWindow
{
  [super didMoveToWindow];
  [self updateMotionRegistration];
}

- (void)appWillResignActive:(NSNotification *)notification
{
  _renderingPaused = YES;
  [self updateMotionRegistration];
}

- (void)appDidBecomeActive:(NSNotification *)notification
{
  _renderingPaused = NO;
  [self updateMotionRegistration];
}

- (void)updateMotionRegistration
{
  BOOL shouldRun = (self.window != nil) && !_renderingPaused
      && ((_rotationMode & TiPanoramaRotationModeGyro) != 0)
      && [self.motionManager isDeviceMotionAvailable];

  if (shouldRun && !_motionActive) {
    _motionActive = YES;
    __weak TiPanoramaView *weakSelf = self;
    [self.motionManager startDeviceMotionUpdatesUsingReferenceFrame:CMAttitudeReferenceFrameXArbitraryZVertical
                                                            toQueue:[NSOperationQueue mainQueue]
                                                        withHandler:^(CMDeviceMotion *motion, NSError *error) {
                                                          if (motion != nil) {
                                                            [weakSelf handleDeviceMotion:motion];
                                                          }
                                                        }];
  } else if (!shouldRun && _motionActive) {
    _motionActive = NO;
    [_motionManager stopDeviceMotionUpdates];
  }
}

// Derive the direction the back of the device points at (the "camera"
// direction) from the attitude and convert it to yaw/heading and pitch.
// Roll is intentionally ignored so the horizon stays level, which also
// makes the math independent of screen rotation.
- (void)handleDeviceMotion:(CMDeviceMotion *)motion
{
  CMRotationMatrix m = motion.attitude.rotationMatrix;

  // The camera looks along the device's -Z axis. Its world direction is the
  // negated third column of the device-to-reference rotation matrix, with
  // reference axes X/Y horizontal and Z up.
  double dirX = -m.m13;
  double dirY = -m.m23;
  double dirUp = -m.m33;

  _sensorYaw = atan2(dirX, dirY) * 180.0 / M_PI;
  _sensorPitch = asin(MAX(-1.0, MIN(1.0, dirUp))) * 180.0 / M_PI;
  [self updateCamera];
}

#pragma mark Camera

- (void)updateCamera
{
  if (_cameraNode == nil) {
    return;
  }
  CGFloat pitch = TiPanoramaClamp(_sensorPitch + _touchPitch, -kMaxPitch, kMaxPitch);
  CGFloat yaw = _sensorYaw + _touchYaw;
  _cameraNode.eulerAngles = SCNVector3Make((float)(pitch * M_PI / 180.0), (float)(-yaw * M_PI / 180.0), 0);
}

@end
