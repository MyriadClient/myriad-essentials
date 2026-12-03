package dev.myriadclient.essentials.modules.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Free Look's and Camera Tweaks' scroll distance: a ratio a notch, within bounds; a reset jumps there. */
class CameraDistanceTest {
	@Test
	void scrollStepsByRatioWithinBounds() {
		CameraDistance d = new CameraDistance(4, () -> true);
		d.scroll(1);
		assertEquals(4 / 1.15f, d.target(), 1e-5);
		// A touchpad's fraction of a notch is a whole step too.
		d.scroll(-0.2);
		assertEquals(4, d.target(), 1e-5);
		for (int i = 0; i < 100; i++) d.scroll(1);
		assertEquals(CameraDistance.MIN, d.target());
		for (int i = 0; i < 100; i++) d.scroll(-1);
		assertEquals(CameraDistance.MAX, d.target());
	}

	@Test
	void resetJumps() {
		CameraDistance d = new CameraDistance(4, () -> true);
		d.scroll(-1);
		d.reset(8);
		assertEquals(8, d.get());
		assertEquals(8, d.target());
	}
}
