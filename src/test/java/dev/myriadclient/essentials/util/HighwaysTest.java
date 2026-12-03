package dev.myriadclient.essentials.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HighwaysTest {
	/** Minecraft's yaw for the way you face: south 0, west 90, north 180, east -90. */
	private static final float EAST = -90, WEST = 90, SOUTH = 0, NORTH = 180;

	private static Highways.Near near(double x, double z, float yaw) {
		return Highways.near(x, z, yaw, 8);
	}

	@Test
	void anAxisHighwayIsFoundEitherWayAlongIt() {
		Highways.Near east = near(1200.5, 2.5, EAST);
		assertNotNull(east);
		assertEquals("+X", east.stretch().highway().name());
		assertEquals(-90, east.yaw(), 1e-3);
		assertEquals(0.5, east.z(), 1e-9);
		assertEquals(2, Math.abs(east.off()), 1e-9);
		Highways.Near west = near(1200.5, 2.5, WEST);
		assertNotNull(west);
		assertEquals("+X", west.stretch().highway().name());
		assertEquals(90, west.yaw(), 1e-3);
	}

	@Test
	void facingAcrossOrTooFarToTheSideFindsNothing() {
		assertNull(near(1200.5, 0.5, SOUTH));
		assertNull(near(1200.5, 10.5, EAST));
		// Within 22.5° of the way it runs still counts.
		assertNotNull(near(1200.5, 0.5, EAST + 20));
	}

	@Test
	void ringsDiamondsGridAndDiagonalsAreFoundTheWayTheyRun() {
		Highways.Near ring = near(1000.5, 300.5, SOUTH);
		assertNotNull(ring);
		assertEquals("1k Ring", ring.stretch().highway().name());
		// Past its corner by less than the range: still the ring.
		assertEquals("1k Ring", near(1000.5, 1003.5, SOUTH).stretch().highway().name());

		Highways.Near diagonal = near(2000.5, 2003.5, -45);
		assertNotNull(diagonal);
		assertEquals("SE Diagonal", diagonal.stretch().highway().name());
		assertEquals(-45, diagonal.yaw(), 1e-3);

		// Where the 25k diamond crosses the SE diagonal: the one that runs the way you face.
		assertEquals("25k Diamond", near(12500.5, 12500.5, 45).stretch().highway().name());
		assertEquals("SE Diagonal", near(12500.5, 12500.5, -45).stretch().highway().name());

		assertEquals("-15k N/S Grid", near(-14999.5, 20000, NORTH).stretch().highway().name());
		assertNull(near(-15000.5, 51_000, NORTH), "the grid ends at 50k");
	}

	@Test
	void theNearestOfTwoParallelHighwaysWins() {
		// Two roads running east 2500 apart: the one you're beside.
		assertEquals("7.5k Ring", near(3000.5, 7502.5, EAST).stretch().highway().name());
		assertEquals("+5k E/W Grid", near(3000.5, 5003.5, EAST).stretch().highway().name());
	}

	@Test
	void aRouteTurnsAtCrossingsAndEndsNearestTheDestination() {
		// From +X at 1200 to beside the 1k ring's east side, 600 south: west to the ring, then south along it.
		var legs = Highways.route(1200.5, 2.5, 1003.5, 600.5, 8, Highways.Avoid.NOTHING);
		assertNotNull(legs);
		assertEquals(2, legs.size(), legs.toString());
		assertEquals("+X", legs.get(0).stretch().highway().name());
		assertEquals(90, legs.get(0).yaw(), 1e-3);
		assertEquals(1000.5, legs.get(0).toX(), 1e-6);
		assertEquals("1k Ring", legs.get(1).stretch().highway().name());
		assertEquals(0, legs.get(1).yaw(), 1e-3);
		assertEquals(600.5, legs.get(1).toZ(), 1e-6);
	}

	@Test
	void straightThroughTheMiddleIsOneLeg() {
		var legs = Highways.route(3000.5, 0.5, -3000.5, 0.5, 8, Highways.Avoid.NOTHING);
		assertNotNull(legs);
		assertEquals(1, legs.size(), legs.toString());
		assertEquals(6001, legs.getFirst().length(), 1e-6);
	}

	@Test
	void aRouteGoesRoundWhatItMustAvoidAndNeedsAHighwayToStartFrom() {
		Highways.Avoid blockedWest = (s, from, to) -> s.highway().name().equals("+X") && from < 1100 && to > 100;
		var legs = Highways.route(1200.5, 0.5, -1200.5, 0.5, 8, blockedWest);
		assertNotNull(legs);
		for (var leg : legs) {
			if (!leg.stretch().highway().name().equals("+X")) continue;
			assertTrue(Math.min(leg.fromX(), leg.toX()) >= 1100, "went down the blocked part: " + leg);
		}
		assertNull(Highways.route(1200.5, 300.5, 0, 0, 8, Highways.Avoid.NOTHING), "not beside a highway");
		assertEquals(0, Highways.route(1200.5, 0.5, 1200.5, 3.5, 8, Highways.Avoid.NOTHING).size(), "already there");
	}

	@Test
	void blockedReportsAreReadAndRoutedRound() {
		// The site's shape: one entry per stretch, clean or blocked; rings and diamonds aren't read.
		String json = """
			[{"highway_id": "+X", "coord_from": 1, "coord_to": 9095, "status": "clean"},
			 {"highway_id": "+X", "coord_from": 9095, "coord_to": 10000, "status": "blocked", "note": "trap"},
			 {"highway_id": "SE", "coord_from": 100, "coord_to": 200, "status": "blocked"},
			 {"highway_id": "diamond_25000_NE", "coord_from": 50, "coord_to": 5000, "status": "blocked"}]""";
		var blocked = Highways.Reports.parse(com.google.gson.JsonParser.parseString(json));
		assertEquals(2, blocked.size(), blocked.toString());
		assertEquals(new Highways.Reports.Blocked("+X", 9095, 10000), blocked.get(0));
		assertEquals("SE Diagonal", blocked.get(1).highway());
		assertEquals(100 * Math.sqrt(2), blocked.get(1).from(), 1e-9);
	}

	@Test
	void distancesAreNamedAsTheMapNamesThem() {
		assertEquals("200", Highways.distance(200));
		assertEquals("1.5k", Highways.distance(1500));
		assertEquals("62.5k", Highways.distance(62_500));
		assertEquals("1.569M", Highways.distance(1_568_852));
		assertEquals("3.75M", Highways.distance(3_750_000));
		assertEquals(21 * 4, Highways.STRETCHES.stream().filter(s -> s.highway().kind() == Highways.Kind.RING).count());
	}
}
