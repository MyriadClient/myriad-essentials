package dev.myriadclient.essentials.modules.render;

import dev.myriadclient.api.module.Modules;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;

/**
 * A third-person camera distance that the scroll wheel moves nearer or further, the camera easing there: Free Look's and
 * Camera Tweaks'. This addon's CameraMixin backs the camera off by the one in use, {@link #current()}.
 */
public final class CameraDistance {
	/** The nearest and furthest the camera goes. */
	public static final float MIN = 1, MAX = 30;
	/** How much one scroll notch moves the camera: a ratio, so it feels the same near and far. */
	private static final float SCROLL_STEP = 1.15f;

	private final BooleanSupplier clips;
	/** Where scrolling has put the camera, and where it is now, easing towards it. */
	private float target, distance;
	private long lastFrameNanos;

	/** Starts at {@code start}; {@code clips} says whether it goes through blocks ({@link #clips()}). */
	CameraDistance(float start, BooleanSupplier clips) {
		this.clips = clips;
		reset(start);
	}

	/**
	 * The distance the third-person camera backs off by now: Free Look's while it's on (it wins), else Camera Tweaks'
	 * while that's on, else null for vanilla's own.
	 */
	public static @Nullable CameraDistance current() {
		FreeLook freeLook = Modules.active(FreeLook.class);
		if (freeLook != null) return freeLook.camera;
		CameraTweaks tweaks = Modules.active(CameraTweaks.class);
		return tweaks != null ? tweaks.camera() : null;
	}

	/** Whether the camera holds this distance through blocks, rather than being pulled in front of them as in vanilla. */
	public boolean clips() {
		return clips.getAsBoolean();
	}

	/** Puts the camera at {@code d} straight away. */
	void reset(float d) {
		target = distance = d;
		lastFrameNanos = System.nanoTime();
	}

	/** Eases the camera to {@code d}. */
	void easeTo(float d) {
		target = d;
	}

	/** One scroll of the wheel: up (away from you) brings the camera nearer, down sends it further. */
	void scroll(double vertical) {
		target = Math.clamp(vertical > 0 ? target / SCROLL_STEP : target * SCROLL_STEP, MIN, MAX);
	}

	/** Where scrolling has put the camera: where it's easing to. */
	float target() {
		return target;
	}

	/** The distance this frame, a step nearer {@link #target()}; called once a frame. */
	public float get() {
		long now = System.nanoTime();
		float seconds = Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
		lastFrameNanos = now;
		// Eases in about a tenth of a second, whatever the frame rate.
		distance += (target - distance) * (1 - (float) Math.exp(-seconds * 20));
		return distance;
	}
}
