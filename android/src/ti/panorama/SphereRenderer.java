/**
 * ti.panorama
 *
 * OpenGL ES 2.0 renderer that draws an equirectangular panorama texture on
 * the inside of a sphere, with the camera fixed at the sphere's center.
 *
 * Orientation state is split into a sensor part and a touch part so both
 * input sources compose: the rendered direction is sensor + touch offset.
 */
package ti.panorama;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class SphereRenderer implements GLSurfaceView.Renderer
{
	private static final String TAG = "TiPanorama";

	private static final int STACKS = 48;
	private static final int SLICES = 96;

	private static final float MIN_FOV = 30f;
	private static final float MAX_FOV = 110f;
	private static final float MAX_PITCH = 89f;

	private static final String VERTEX_SHADER =
		"uniform mat4 uMvpMatrix;\n"
		+ "attribute vec4 aPosition;\n"
		+ "attribute vec2 aTexCoord;\n"
		+ "varying vec2 vTexCoord;\n"
		+ "void main() {\n"
		+ "  gl_Position = uMvpMatrix * aPosition;\n"
		+ "  vTexCoord = aTexCoord;\n"
		+ "}\n";

	private static final String FRAGMENT_SHADER =
		"precision mediump float;\n"
		+ "uniform sampler2D uTexture;\n"
		+ "varying vec2 vTexCoord;\n"
		+ "void main() {\n"
		+ "  gl_FragColor = texture2D(uTexture, vTexCoord);\n"
		+ "}\n";

	private FloatBuffer vertexBuffer;
	private FloatBuffer texCoordBuffer;
	private ShortBuffer indexBuffer;
	private int indexCount;

	private int program;
	private int aPositionHandle;
	private int aTexCoordHandle;
	private int uMvpHandle;
	private int uTextureHandle;
	private int textureId;

	private final float[] projectionMatrix = new float[16];
	private final float[] viewMatrix = new float[16];
	private final float[] mvpMatrix = new float[16];

	private volatile float touchYaw = 0f;
	private volatile float touchPitch = 0f;
	private volatile float sensorYaw = 0f;
	private volatile float sensorPitch = 0f;
	private volatile float fov = PanoramaView.DEFAULT_FOV;

	private final Object bitmapLock = new Object();
	private Bitmap pendingBitmap;
	private Bitmap currentBitmap;
	// Set when the GL context was recreated and the current bitmap must be
	// uploaded again.
	private boolean reuploadCurrent = false;

	private int surfaceWidth = 1;
	private int surfaceHeight = 1;

	public SphereRenderer()
	{
		buildSphere();
	}

	// State setters, callable from any thread.

	public void setBitmap(Bitmap bitmap)
	{
		synchronized (bitmapLock) {
			pendingBitmap = bitmap;
		}
	}

	public void addTouchDelta(float deltaYaw, float deltaPitch)
	{
		touchYaw += deltaYaw;
		touchPitch = clamp(touchPitch + deltaPitch, -MAX_PITCH, MAX_PITCH);
	}

	public void setSensorOrientation(float yaw, float pitch)
	{
		sensorYaw = yaw;
		sensorPitch = pitch;
	}

	public void setFov(float value)
	{
		fov = clamp(value, MIN_FOV, MAX_FOV);
	}

	public float getFov()
	{
		return fov;
	}

	// GLSurfaceView.Renderer

	@Override
	public void onSurfaceCreated(GL10 unused, EGLConfig config)
	{
		GLES20.glClearColor(0f, 0f, 0f, 1f);
		GLES20.glDisable(GLES20.GL_DEPTH_TEST);
		GLES20.glDisable(GLES20.GL_CULL_FACE);

		program = buildProgram();
		aPositionHandle = GLES20.glGetAttribLocation(program, "aPosition");
		aTexCoordHandle = GLES20.glGetAttribLocation(program, "aTexCoord");
		uMvpHandle = GLES20.glGetUniformLocation(program, "uMvpMatrix");
		uTextureHandle = GLES20.glGetUniformLocation(program, "uTexture");

		// A fresh context means all previously uploaded textures are gone.
		textureId = 0;
		synchronized (bitmapLock) {
			reuploadCurrent = (currentBitmap != null);
		}
	}

	@Override
	public void onSurfaceChanged(GL10 unused, int width, int height)
	{
		surfaceWidth = Math.max(1, width);
		surfaceHeight = Math.max(1, height);
		GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
	}

	@Override
	public void onDrawFrame(GL10 unused)
	{
		Bitmap upload = null;
		synchronized (bitmapLock) {
			if (pendingBitmap != null) {
				upload = pendingBitmap;
				pendingBitmap = null;
				reuploadCurrent = false;
			} else if (reuploadCurrent) {
				upload = currentBitmap;
				reuploadCurrent = false;
			}
		}
		if (upload != null) {
			uploadTexture(upload);
		}

		GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
		if (textureId == 0 || program == 0) {
			return;
		}

		float aspect = surfaceWidth / (float) surfaceHeight;
		Matrix.perspectiveM(projectionMatrix, 0, fov, aspect, 0.1f, 10f);

		float pitch = clamp(sensorPitch + touchPitch, -MAX_PITCH, MAX_PITCH);
		float yaw = sensorYaw + touchYaw;
		Matrix.setIdentityM(viewMatrix, 0);
		Matrix.rotateM(viewMatrix, 0, -pitch, 1f, 0f, 0f);
		Matrix.rotateM(viewMatrix, 0, yaw, 0f, 1f, 0f);
		Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, viewMatrix, 0);

		GLES20.glUseProgram(program);
		GLES20.glUniformMatrix4fv(uMvpHandle, 1, false, mvpMatrix, 0);

		GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
		GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
		GLES20.glUniform1i(uTextureHandle, 0);

		GLES20.glEnableVertexAttribArray(aPositionHandle);
		GLES20.glVertexAttribPointer(aPositionHandle, 3, GLES20.GL_FLOAT, false, 0, vertexBuffer);
		GLES20.glEnableVertexAttribArray(aTexCoordHandle);
		GLES20.glVertexAttribPointer(aTexCoordHandle, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer);

		GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, indexBuffer);

		GLES20.glDisableVertexAttribArray(aPositionHandle);
		GLES20.glDisableVertexAttribArray(aTexCoordHandle);
	}

	// Geometry: unit sphere with duplicated seam vertices so the texture can
	// use CLAMP_TO_EDGE (required for non-power-of-two textures in ES 2.0).
	// The U coordinate runs against longitude so the image reads correctly
	// from the inside of the sphere.
	private void buildSphere()
	{
		int vertexCount = (STACKS + 1) * (SLICES + 1);
		float[] vertices = new float[vertexCount * 3];
		float[] texCoords = new float[vertexCount * 2];
		short[] indices = new short[STACKS * SLICES * 6];

		int v = 0;
		int t = 0;
		for (int i = 0; i <= STACKS; i++) {
			double lat = (Math.PI / 2.0) - (Math.PI * i / STACKS);
			double cosLat = Math.cos(lat);
			double sinLat = Math.sin(lat);
			for (int j = 0; j <= SLICES; j++) {
				double lon = 2.0 * Math.PI * j / SLICES;
				vertices[v++] = (float) (cosLat * Math.sin(lon));
				vertices[v++] = (float) sinLat;
				vertices[v++] = (float) (cosLat * Math.cos(lon));
				texCoords[t++] = 1f - ((float) j / SLICES);
				texCoords[t++] = (float) i / STACKS;
			}
		}

		int k = 0;
		for (int i = 0; i < STACKS; i++) {
			for (int j = 0; j < SLICES; j++) {
				short a = (short) (i * (SLICES + 1) + j);
				short b = (short) (a + SLICES + 1);
				indices[k++] = a;
				indices[k++] = b;
				indices[k++] = (short) (a + 1);
				indices[k++] = b;
				indices[k++] = (short) (b + 1);
				indices[k++] = (short) (a + 1);
			}
		}
		indexCount = indices.length;

		vertexBuffer = ByteBuffer.allocateDirect(vertices.length * 4)
			.order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices);
		vertexBuffer.position(0);
		texCoordBuffer = ByteBuffer.allocateDirect(texCoords.length * 4)
			.order(ByteOrder.nativeOrder()).asFloatBuffer().put(texCoords);
		texCoordBuffer.position(0);
		indexBuffer = ByteBuffer.allocateDirect(indices.length * 2)
			.order(ByteOrder.nativeOrder()).asShortBuffer().put(indices);
		indexBuffer.position(0);
	}

	private void uploadTexture(Bitmap bitmap)
	{
		// Panorama sources are often larger than the GPU allows; scale down
		// while keeping the 2:1 equirectangular aspect ratio.
		int[] maxSize = new int[1];
		GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxSize, 0);
		int maxTextureSize = Math.max(1024, maxSize[0]);
		if (bitmap.getWidth() > maxTextureSize || bitmap.getHeight() > maxTextureSize) {
			float scale = Math.min(
				maxTextureSize / (float) bitmap.getWidth(),
				maxTextureSize / (float) bitmap.getHeight());
			int width = Math.max(1, Math.round(bitmap.getWidth() * scale));
			int height = Math.max(1, Math.round(bitmap.getHeight() * scale));
			Log.i(TAG, "Panorama image " + bitmap.getWidth() + "x" + bitmap.getHeight()
				+ " exceeds GL_MAX_TEXTURE_SIZE (" + maxTextureSize + "), scaling to "
				+ width + "x" + height + ".");
			bitmap = Bitmap.createScaledBitmap(bitmap, width, height, true);
		}

		if (textureId == 0) {
			int[] ids = new int[1];
			GLES20.glGenTextures(1, ids, 0);
			textureId = ids[0];
		}
		GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
		GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);

		synchronized (bitmapLock) {
			currentBitmap = bitmap;
		}
	}

	private int buildProgram()
	{
		int vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
		int fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
		if (vertexShader == 0 || fragmentShader == 0) {
			return 0;
		}

		int glProgram = GLES20.glCreateProgram();
		GLES20.glAttachShader(glProgram, vertexShader);
		GLES20.glAttachShader(glProgram, fragmentShader);
		GLES20.glLinkProgram(glProgram);

		int[] status = new int[1];
		GLES20.glGetProgramiv(glProgram, GLES20.GL_LINK_STATUS, status, 0);
		if (status[0] == 0) {
			Log.e(TAG, "Failed to link panorama shader program: "
				+ GLES20.glGetProgramInfoLog(glProgram));
			GLES20.glDeleteProgram(glProgram);
			glProgram = 0;
		}
		GLES20.glDeleteShader(vertexShader);
		GLES20.glDeleteShader(fragmentShader);
		return glProgram;
	}

	private int compileShader(int type, String source)
	{
		int shader = GLES20.glCreateShader(type);
		GLES20.glShaderSource(shader, source);
		GLES20.glCompileShader(shader);

		int[] status = new int[1];
		GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
		if (status[0] == 0) {
			Log.e(TAG, "Failed to compile panorama shader: " + GLES20.glGetShaderInfoLog(shader));
			GLES20.glDeleteShader(shader);
			return 0;
		}
		return shader;
	}

	private static float clamp(float value, float min, float max)
	{
		return Math.max(min, Math.min(max, value));
	}
}
