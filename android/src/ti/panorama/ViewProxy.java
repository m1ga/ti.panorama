/**
 * ti.panorama
 *
 * Proxy for the panorama view. Created from JavaScript via:
 *
 *   const Panorama = require('ti.panorama');
 *   const view = Panorama.createView({
 *       image: '/panorama.jpg',
 *       rotationMode: Panorama.ROTATION_MODE_BOTH
 *   });
 */
package ti.panorama;

import android.app.Activity;

import org.appcelerator.kroll.annotations.Kroll;
import org.appcelerator.titanium.proxy.TiViewProxy;
import org.appcelerator.titanium.view.TiUIView;

// clang-format off
@Kroll.proxy(creatableInModule = TiPanoramaModule.class,
	propertyAccessors = {
		PanoramaView.PROPERTY_IMAGE,
		PanoramaView.PROPERTY_ROTATION_MODE,
		PanoramaView.PROPERTY_FOV
	})
// clang-format on
public class ViewProxy extends TiViewProxy
{
	public ViewProxy()
	{
		super();
		defaultValues.put(PanoramaView.PROPERTY_ROTATION_MODE, TiPanoramaModule.ROTATION_MODE_TOUCH);
		defaultValues.put(PanoramaView.PROPERTY_FOV, PanoramaView.DEFAULT_FOV);
	}

	@Override
	public TiUIView createView(Activity activity)
	{
		TiUIView view = new PanoramaView(this);
		view.getLayoutParams().autoFillsWidth = true;
		view.getLayoutParams().autoFillsHeight = true;
		return view;
	}

	@Override
	public String getApiName()
	{
		return "ti.panorama.View";
	}
}
