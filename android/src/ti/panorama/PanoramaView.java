/**
 * ti.panorama
 *
 * TiUIView implementation backing ti.panorama's view proxy. Hosts the
 * OpenGL surface, translates Titanium properties into renderer state and
 * loads the panorama bitmap off the UI thread.
 */
package ti.panorama;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;

import org.appcelerator.kroll.KrollDict;
import org.appcelerator.kroll.KrollProxy;
import org.appcelerator.kroll.common.Log;
import org.appcelerator.titanium.TiBaseActivity;
import org.appcelerator.titanium.TiLifecycle;
import org.appcelerator.titanium.proxy.TiViewProxy;
import org.appcelerator.titanium.util.TiConvert;
import org.appcelerator.titanium.view.TiDrawableReference;
import org.appcelerator.titanium.view.TiUIView;

public class PanoramaView extends TiUIView implements TiLifecycle.OnLifecycleEvent
{
	private static final String TAG = "TiPanorama";

	public static final String PROPERTY_IMAGE = "image";
	public static final String PROPERTY_ROTATION_MODE = "rotationMode";
	public static final String PROPERTY_FOV = "fov";
	public static final float DEFAULT_FOV = 75f;

	public static final String EVENT_LOAD = "load";
	public static final String EVENT_ERROR = "error";

	private final PanoramaGLView glView;

	public PanoramaView(TiViewProxy proxy)
	{
		super(proxy);

		glView = new PanoramaGLView(proxy.getActivity());
		setNativeView(glView);

		Activity activity = proxy.getActivity();
		if (activity instanceof TiBaseActivity) {
			((TiBaseActivity) activity).addOnLifecycleEventListener(this);
		}
	}

	// The GL view handles drag/pinch gestures itself; keep Titanium's
	// generic touch handling from intercepting them.
	@Override
	protected boolean allowRegisterForTouch()
	{
		return false;
	}

	@Override
	public void processProperties(KrollDict d)
	{
		super.processProperties(d);

		if (d.containsKey(PROPERTY_ROTATION_MODE)) {
			glView.setRotationMode(parseRotationMode(d.get(PROPERTY_ROTATION_MODE)));
		}
		if (d.containsKey(PROPERTY_FOV)) {
			glView.getSphereRenderer().setFov(TiConvert.toFloat(d.get(PROPERTY_FOV), DEFAULT_FOV));
		}
		if (d.containsKey(PROPERTY_IMAGE)) {
			loadImage(d.get(PROPERTY_IMAGE));
		}
	}

	@Override
	public void propertyChanged(String key, Object oldValue, Object newValue, KrollProxy proxy)
	{
		if (PROPERTY_IMAGE.equals(key)) {
			loadImage(newValue);
		} else if (PROPERTY_ROTATION_MODE.equals(key)) {
			glView.setRotationMode(parseRotationMode(newValue));
		} else if (PROPERTY_FOV.equals(key)) {
			glView.getSphereRenderer().setFov(TiConvert.toFloat(newValue, DEFAULT_FOV));
		} else {
			super.propertyChanged(key, oldValue, newValue, proxy);
		}
	}

	@Override
	public void release()
	{
		Activity activity = (proxy != null) ? proxy.getActivity() : null;
		if (activity instanceof TiBaseActivity) {
			((TiBaseActivity) activity).removeOnLifecycleEventListener(this);
		}
		glView.pauseRendering();
		super.release();
	}

	// Accepts the module's ROTATION_MODE_* constants as well as the
	// strings "touch", "gyro" and "both".
	private int parseRotationMode(Object value)
	{
		if (value instanceof String) {
			String mode = ((String) value).trim().toLowerCase();
			if ("gyro".equals(mode)) {
				return TiPanoramaModule.ROTATION_MODE_GYRO;
			} else if ("both".equals(mode)) {
				return TiPanoramaModule.ROTATION_MODE_BOTH;
			} else if ("touch".equals(mode)) {
				return TiPanoramaModule.ROTATION_MODE_TOUCH;
			}
			Log.w(TAG, "Unknown rotationMode \"" + mode + "\", falling back to touch.");
			return TiPanoramaModule.ROTATION_MODE_TOUCH;
		}
		return TiConvert.toInt(value, TiPanoramaModule.ROTATION_MODE_TOUCH);
	}

	// Decodes the panorama on a background thread. Supports the usual
	// Titanium image sources: app-relative paths, files, blobs and URLs.
	private void loadImage(final Object value)
	{
		if (value == null) {
			return;
		}
		final TiViewProxy viewProxy = getProxy();
		Thread loader = new Thread(new Runnable() {
			@Override
			public void run()
			{
				try {
					TiDrawableReference ref = TiDrawableReference.fromObject(viewProxy, value);
					Bitmap bitmap = ref.getBitmap();
					if (bitmap != null) {
						glView.setBitmap(bitmap);
						if (viewProxy != null) {
							viewProxy.fireEvent(EVENT_LOAD, new KrollDict());
						}
					} else {
						fireError("Unable to decode panorama image.");
					}
				} catch (Throwable t) {
					Log.e(TAG, "Failed to load panorama image: " + t.getMessage(), t);
					fireError(t.getMessage());
				}
			}
		}, "TiPanoramaImageLoader");
		loader.start();
	}

	private void fireError(String message)
	{
		TiViewProxy viewProxy = getProxy();
		if (viewProxy != null) {
			KrollDict data = new KrollDict();
			data.put("message", (message != null) ? message : "Unknown error");
			viewProxy.fireEvent(EVENT_ERROR, data);
		}
	}

	// Activity lifecycle: stop the GL thread and motion sensor while the
	// hosting activity is in the background.

	@Override
	public void onCreate(Activity activity, Bundle savedInstanceState)
	{
	}

	@Override
	public void onStart(Activity activity)
	{
	}

	@Override
	public void onResume(Activity activity)
	{
		glView.resumeRendering();
	}

	@Override
	public void onPause(Activity activity)
	{
		glView.pauseRendering();
	}

	@Override
	public void onStop(Activity activity)
	{
	}

	@Override
	public void onDestroy(Activity activity)
	{
	}
}
