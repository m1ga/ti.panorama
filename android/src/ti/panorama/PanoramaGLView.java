/**
 * ti.panorama
 *
 * GLSurfaceView that renders the panorama sphere and feeds it user input:
 *  - one-finger drag rotates the camera (yaw/pitch), pinch zooms the FOV
 *  - the ROTATION_VECTOR sensor rotates the camera with device movement
 *
 * Both input sources can be active at the same time (MODE_TOUCH | MODE_GYRO);
 * touch is then applied as an offset on top of the sensor orientation.
 */
package ti.panorama;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.opengl.GLSurfaceView;
import android.util.Log;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

public class PanoramaGLView extends GLSurfaceView implements SensorEventListener
{
	private static final String TAG = "TiPanorama";

	public static final int MODE_TOUCH = 1;
	public static final int MODE_GYRO = 2;

	private final SphereRenderer renderer;
	private final SensorManager sensorManager;
	private final Sensor rotationSensor;
	private final ScaleGestureDetector scaleDetector;

	// Scratch buffers for sensor math (only touched on the sensor thread).
	private final float[] rotationMatrix = new float[9];
	private final float[] truncatedValues = new float[4];

	private int rotationMode = MODE_TOUCH;
	private boolean attachedToWindow = false;
	private boolean renderingPaused = false;
	private boolean sensorRegistered = false;

	private int activePointerId = MotionEvent.INVALID_POINTER_ID;
	private float lastTouchX;
	private float lastTouchY;

	public PanoramaGLView(Context context)
	{
		super(context);

		setEGLContextClientVersion(2);
		renderer = new SphereRenderer();
		setRenderer(renderer);
		setRenderMode(RENDERMODE_CONTINUOUSLY);
		setPreserveEGLContextOnPause(true);

		sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
		rotationSensor = (sensorManager != null)
			? sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;

		scaleDetector = new ScaleGestureDetector(
			context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
				@Override
				public boolean onScale(ScaleGestureDetector detector)
				{
					float scale = detector.getScaleFactor();
					if (scale > 0f) {
						renderer.setFov(renderer.getFov() / scale);
					}
					return true;
				}
			});
	}

	public SphereRenderer getSphereRenderer()
	{
		return renderer;
	}

	public void setBitmap(Bitmap bitmap)
	{
		renderer.setBitmap(bitmap);
	}

	public void setRotationMode(int mode)
	{
		rotationMode = mode;
		if ((mode & MODE_GYRO) == 0) {
			renderer.setSensorOrientation(0f, 0f);
		}
		if ((mode & MODE_GYRO) != 0 && rotationSensor == null) {
			Log.w(TAG, "Gyro rotation requested, but this device has no rotation vector sensor.");
		}
		updateSensorRegistration();
	}

	public void pauseRendering()
	{
		if (!renderingPaused) {
			renderingPaused = true;
			updateSensorRegistration();
			onPause();
		}
	}

	public void resumeRendering()
	{
		if (renderingPaused) {
			renderingPaused = false;
			onResume();
			updateSensorRegistration();
		}
	}

	@Override
	protected void onAttachedToWindow()
	{
		super.onAttachedToWindow();
		attachedToWindow = true;
		updateSensorRegistration();
	}

	@Override
	protected void onDetachedFromWindow()
	{
		attachedToWindow = false;
		updateSensorRegistration();
		super.onDetachedFromWindow();
	}

	private void updateSensorRegistration()
	{
		boolean shouldRegister = attachedToWindow && !renderingPaused
			&& ((rotationMode & MODE_GYRO) != 0) && (rotationSensor != null);

		if (shouldRegister && !sensorRegistered) {
			sensorRegistered =
				sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
		} else if (!shouldRegister && sensorRegistered) {
			sensorManager.unregisterListener(this);
			sensorRegistered = false;
		}
	}

	// Touch rotation: drag moves the panorama with the finger, scaled so a
	// full view height of drag equals one vertical field of view.

	@Override
	public boolean onTouchEvent(MotionEvent event)
	{
		if ((rotationMode & MODE_TOUCH) == 0) {
			return super.onTouchEvent(event);
		}

		scaleDetector.onTouchEvent(event);

		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN:
				activePointerId = event.getPointerId(0);
				lastTouchX = event.getX();
				lastTouchY = event.getY();
				break;

			case MotionEvent.ACTION_MOVE: {
				if (scaleDetector.isInProgress()) {
					break;
				}
				int pointerIndex = event.findPointerIndex(activePointerId);
				if (pointerIndex < 0) {
					break;
				}
				float x = event.getX(pointerIndex);
				float y = event.getY(pointerIndex);
				float degreesPerPixel = renderer.getFov() / Math.max(1, getHeight());
				renderer.addTouchDelta(
					-(x - lastTouchX) * degreesPerPixel, (y - lastTouchY) * degreesPerPixel);
				lastTouchX = x;
				lastTouchY = y;
				break;
			}

			case MotionEvent.ACTION_POINTER_UP: {
				int upIndex = event.getActionIndex();
				if (event.getPointerId(upIndex) == activePointerId) {
					int newIndex = (upIndex == 0) ? 1 : 0;
					activePointerId = event.getPointerId(newIndex);
					lastTouchX = event.getX(newIndex);
					lastTouchY = event.getY(newIndex);
				}
				break;
			}

			case MotionEvent.ACTION_UP:
				performClick();
				activePointerId = MotionEvent.INVALID_POINTER_ID;
				break;

			case MotionEvent.ACTION_CANCEL:
				activePointerId = MotionEvent.INVALID_POINTER_ID;
				break;
		}
		return true;
	}

	@Override
	public boolean performClick()
	{
		return super.performClick();
	}

	// Gyro rotation: derive the direction the back of the device points at
	// (the "camera" direction) from the rotation vector and convert it to
	// yaw/heading and pitch. Roll is intentionally ignored so the horizon
	// stays level, which also makes the math independent of screen rotation.

	@Override
	public void onSensorChanged(SensorEvent event)
	{
		if (event.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) {
			return;
		}

		// Some devices report more than 4 values, which older Android
		// versions of getRotationMatrixFromVector() reject.
		float[] values = event.values;
		if (values.length > 4) {
			System.arraycopy(values, 0, truncatedValues, 0, 4);
			values = truncatedValues;
		}
		try {
			SensorManager.getRotationMatrixFromVector(rotationMatrix, values);
		} catch (IllegalArgumentException e) {
			return;
		}

		// The camera looks along the device's -Z axis. Its world direction is
		// the negated third column of the device-to-world rotation matrix,
		// with world axes X=east, Y=north, Z=up.
		float dirEast = -rotationMatrix[2];
		float dirNorth = -rotationMatrix[5];
		float dirUp = -rotationMatrix[8];

		float yaw = (float) Math.toDegrees(Math.atan2(dirEast, dirNorth));
		float pitch = (float) Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, dirUp))));
		renderer.setSensorOrientation(yaw, pitch);
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy)
	{
	}
}
