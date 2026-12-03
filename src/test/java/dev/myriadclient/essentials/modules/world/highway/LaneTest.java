package dev.myriadclient.essentials.modules.world.highway;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaneTest {
	@Test
	void twoBeesPlusZHighwayFromTheMapLine() {
		// The network's line runs through the middle of the x = 0 blocks; 2b2t's floor there is x -2 to 1, rails at -3 and 2.
		Lane l = HighwayBuilder.onMapLine(0, 1, 0.5, 1000.5, 4, 119);
		assertEquals(-2, l.lo());
		assertEquals(1, l.hi());
		assertEquals(0, l.offMiddle(0, 5000), 1e-9, "the middle is the edge at x = 0");
	}

	@Test
	void evenWidthCentresOnTheNearestEdge() {
		assertEquals(-2, Lane.centred(0, 1, 0.1, 0, 4, 64).lo());
		assertEquals(-1, Lane.centred(0, 1, 0.8, 0, 4, 64).lo());
		assertEquals(-3, Lane.centred(0, 1, -0.6, 0, 4, 64).lo());
		// Along x the rows are z.
		Lane x = Lane.centred(-1, 0, 50, 0.2, 4, 64);
		assertEquals(-2, x.lo());
		assertEquals(1, x.hi());
	}

	@Test
	void oddWidthCentresOnYourBlock() {
		Lane l = Lane.centred(0, -1, 3.7, 0, 3, 64);
		assertEquals(2, l.lo());
		assertEquals(4, l.hi());
		assertEquals(0.5, Math.abs(l.offMiddle(3.0, 0)), 1e-9);
	}

	@Test
	void diagonalsTakeTwiceTheWidthPlusOneRows() {
		Lane ne = HighwayBuilder.onMapLine(1, -1, 0.5, 0.5, 4, 119);
		assertEquals(9, ne.rows());
		assertEquals(-4, ne.lo());
		assertEquals(4, ne.hi());
		Lane se = HighwayBuilder.onMapLine(1, 1, 100.5, 100.5, 4, 119);
		assertEquals(-4, se.lo());
		assertEquals(4, se.hi());
		// The block on the line is in the middle row.
		assertEquals(0, se.row(100, 100));
		assertEquals(0, ne.row(100, -100));
	}

	@Test
	void middlePointIsOnTheMiddleAtThatDistance() {
		for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}}) {
			Lane l = Lane.centred(d[0], d[1], 7.3, -2.9, 3, 64);
			double[] p = l.middlePoint(12.5);
			assertEquals(0, l.offMiddle(p[0], p[1]), 1e-9, "on the middle, way " + d[0] + "," + d[1]);
			assertEquals(12.5, l.along(p[0], p[1]), 1e-9, "that far along, way " + d[0] + "," + d[1]);
		}
	}

	@Test
	void yawAndStepAgree() {
		for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}}) {
			Lane l = new Lane(d[0], d[1], 0, 0, 64);
			int[] back = Lane.step(l.yaw());
			assertEquals(d[0], back[0]);
			assertEquals(d[1], back[1]);
		}
		// South is yaw 0, west 90; 30° rounds to south-west.
		assertEquals(0, Lane.step(0)[0]);
		assertEquals(1, Lane.step(0)[1]);
		assertEquals(-1, Lane.step(90)[0]);
		assertEquals(-1, Lane.step(30)[0]);
		assertEquals(1, Lane.step(30)[1]);
	}

	@Test
	void cellsOfAnAxisStretch() {
		Lane l = Lane.centred(1, 0, 0, 0.1, 4, 64);
		List<int[]> cells = new ArrayList<>();
		l.forEachCell(0, 9.5, l.lo() - 1, l.hi() + 1, (x, z, r, s) -> cells.add(new int[]{x, z, r}));
		// x 0 to 9, rows -3 to 2 (floor and rails).
		assertEquals(60, cells.size());
		for (int[] c : cells) {
			assertTrue(c[0] >= 0 && c[0] <= 9);
			assertEquals(c[1], c[2]);
		}
	}

	@Test
	void cellsOfADiagonalStretchAreUnbroken() {
		Lane l = HighwayBuilder.onMapLine(1, 1, 0.5, 0.5, 4, 64);
		Map<Integer, Integer> perRow = new HashMap<>();
		l.forEachCell(0, 20, l.lo(), l.hi(), (x, z, r, s) -> {
			assertEquals(r, x - z);
			perRow.merge(r, 1, Integer::sum);
		});
		assertEquals(9, perRow.size());
		// 20 blocks along a diagonal: a block every 1.41 along each row.
		for (int n : perRow.values()) assertTrue(n >= 13 && n <= 15, "cells in a row: " + n);
	}
}
