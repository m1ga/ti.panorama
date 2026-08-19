/**
 * ti.panorama
 *
 * Displays an equirectangular (360°) panorama image inside a view and lets
 * the user look around via touch drag and/or the device's motion sensors.
 */
package ti.panorama;

import org.appcelerator.kroll.KrollModule;
import org.appcelerator.kroll.annotations.Kroll;
import org.appcelerator.titanium.TiApplication;

@Kroll.module(name = "TiPanorama", id = "ti.panorama")
public class TiPanoramaModule extends KrollModule
{
	// Values for the panorama view's "rotationMode" property.
	// TOUCH and GYRO are bit flags, so BOTH == TOUCH | GYRO.
	@Kroll.constant
	public static final int ROTATION_MODE_TOUCH = PanoramaGLView.MODE_TOUCH;
	@Kroll.constant
	public static final int ROTATION_MODE_GYRO = PanoramaGLView.MODE_GYRO;
	@Kroll.constant
	public static final int ROTATION_MODE_BOTH = PanoramaGLView.MODE_TOUCH | PanoramaGLView.MODE_GYRO;

	public TiPanoramaModule()
	{
		super();
	}

	@Kroll.onAppCreate
	public static void onAppCreate(TiApplication app)
	{
	}
}
