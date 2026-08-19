// Test harness for the ti.panorama module.
//
// Displays example/panorama.jpg (copied into the app as /panorama.jpg) full
// screen and lets you switch how the camera is rotated:
//   - touch: one-finger drag looks around, pinch zooms (changes fov)
//   - gyro:  move the device around to look around
//   - both:  gyro drives the view, touch drag adds an offset on top

import Panorama from 'ti.panorama';

const win = Ti.UI.createWindow({ backgroundColor: 'black', extendSafeArea: true });

const panoramaView = Panorama.createView({
	image: '/panorama.jpg',
	rotationMode: Panorama.ROTATION_MODE_TOUCH,
	fov: 75
});
panoramaView.addEventListener('load', () => Ti.API.info('Panorama image loaded'));
panoramaView.addEventListener('error', (e) => Ti.API.error(`Panorama failed: ${e.message}`));
win.add(panoramaView);

// Simple mode switcher overlay.
const modes = [
	{ title: 'Touch', value: Panorama.ROTATION_MODE_TOUCH },
	{ title: 'Gyro', value: Panorama.ROTATION_MODE_GYRO },
	{ title: 'Both', value: Panorama.ROTATION_MODE_BOTH }
];
const buttonBar = Ti.UI.createView({ bottom: 30, height: 44, layout: 'horizontal', horizontalWrap: false });
for (const mode of modes) {
	const button = Ti.UI.createButton({
		title: mode.title,
		left: 5,
		backgroundColor: '#66000000',
		color: 'white'
	});
	button.addEventListener('click', () => {
		panoramaView.rotationMode = mode.value;
		Ti.API.info(`rotationMode set to ${mode.title}`);
	});
	buttonBar.add(button);
}
win.add(buttonBar);

win.open();
