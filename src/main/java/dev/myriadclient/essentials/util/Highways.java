package dev.myriadclient.essentials.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.network.Http;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 2b2t's Nether highway network, as netherhighways.org lists it (its public highway list, 1 December 2026): the four
 * axis highways and four diagonals out from 0 0 to the world border, square ring roads (|x| or |z| at a distance),
 * diamond roads (|x| + |z| at a distance), and the grid every 5000 out to 50000 either way.
 * <p>
 * Each is taken to run through the middle of the blocks at its coordinate (the axis highways along the row at z = 0 or
 * x = 0, the diagonals through the blocks where x = z or x = -z). That's only where to look: Recast finds the
 * highway's own floor there and goes down its middle, so one built a block or two over is found all the same.
 */
public final class Highways {
	/** The Nether's world border, where the long highways end. */
	public static final double EDGE = 3_750_000;
	/** How far either way the grid runs. */
	private static final double GRID_EXTENT = 50_000;
	/** A stretch counts as the way you face within this angle of it (either way along it). */
	private static final double ALIGNED = Math.cos(Math.toRadians(22.5));

	public enum Kind {
		AXIS, DIAGONAL, RING, DIAMOND, GRID
	}

	/** One highway: its name as the map gives it, what kind it is, and whether it's paved (else dug through). */
	public record Highway(String name, Kind kind, boolean paved) {
	}

	/** A straight stretch of a highway, between two points on the line through the middle of its blocks. */
	public record Stretch(Highway highway, double x1, double z1, double x2, double z2) {
		public double length() {
			return Math.hypot(x2 - x1, z2 - z1);
		}
	}

	/**
	 * The stretch nearest you that runs the way you face: {@code yaw} its direction the way you face (Minecraft's yaw),
	 * {@code x}, {@code z} the point on its line beside you, {@code off} how far you are to its side.
	 */
	public record Near(Stretch stretch, float yaw, double x, double z, double off) {
	}

	/** Ring and diamond distances, and the paved ones among them (the rest are dug). */
	private static final double[] RINGS = {200, 500, 1000, 1500, 2000, 2500, 7500, 50_000, 55_000, 62_500, 100_000, 125_000, 250_000,
		500_000, 750_000, 1_000_000, 1_250_000, 1_568_852, 1_875_000, 2_500_000, 3_750_000};
	private static final Set<Double> PAVED_RINGS = Set.of(200d, 500d, 1000d, 1500d, 2000d, 125_000d, 250_000d);
	private static final double[] DIAMONDS = {2500, 5000, 25_000, 50_000, 125_000, 250_000, 500_000, 3_750_000};

	public static final List<Stretch> STRETCHES = build();

	private Highways() {
	}

	private static List<Stretch> build() {
		List<Stretch> all = new ArrayList<>();
		double c = 0.5;
		for (int sign : new int[]{1, -1}) {
			all.add(new Stretch(new Highway((sign > 0 ? "+" : "-") + "X", Kind.AXIS, true), c, c, sign * EDGE + c, c));
			all.add(new Stretch(new Highway((sign > 0 ? "+" : "-") + "Z", Kind.AXIS, true), c, c, c, sign * EDGE + c));
		}
		for (int[] d : new int[][]{{1, -1, 0}, {-1, -1, 1}, {1, 1, 2}, {-1, 1, 3}}) {
			String name = new String[]{"NE", "NW", "SE", "SW"}[d[2]] + " Diagonal";
			all.add(new Stretch(new Highway(name, Kind.DIAGONAL, true), c, c, d[0] * EDGE + c, d[1] * EDGE + c));
		}
		for (double r : RINGS) {
			Highway ring = new Highway(distance(r) + " Ring", Kind.RING, PAVED_RINGS.contains(r));
			all.add(new Stretch(ring, -r + c, r + c, r + c, r + c));
			all.add(new Stretch(ring, -r + c, -r + c, r + c, -r + c));
			all.add(new Stretch(ring, r + c, -r + c, r + c, r + c));
			all.add(new Stretch(ring, -r + c, -r + c, -r + c, r + c));
		}
		for (double r : DIAMONDS) {
			Highway diamond = new Highway(distance(r) + " Diamond", Kind.DIAMOND, false);
			all.add(new Stretch(diamond, r + c, c, c, r + c));
			all.add(new Stretch(diamond, c, r + c, -r + c, c));
			all.add(new Stretch(diamond, -r + c, c, c, -r + c));
			all.add(new Stretch(diamond, c, -r + c, r + c, c));
		}
		for (int k = 1; k <= 9; k++) {
			for (int sign : new int[]{1, -1}) {
				double at = sign * 5000.0 * k + c;
				String n = (sign > 0 ? "+" : "-") + distance(5000.0 * k);
				// To the 50k ring's lines at either end, so it's reached from them.
				all.add(new Stretch(new Highway(n + " N/S Grid", Kind.GRID, false), at, -GRID_EXTENT + c, at, GRID_EXTENT + c));
				all.add(new Stretch(new Highway(n + " E/W Grid", Kind.GRID, false), -GRID_EXTENT + c, at, GRID_EXTENT + c, at));
			}
		}
		return List.copyOf(all);
	}

	/** 200, 1.5k, 62.5k, 1.569M: how the map names a distance. */
	public static String distance(double d) {
		if (d >= 1_000_000) return trim(d / 1_000_000, 3) + "M";
		if (d >= 1000) return trim(d / 1000, 1) + "k";
		return trim(d, 0);
	}

	private static String trim(double v, int places) {
		String s = String.format(Locale.ROOT, "%." + places + "f", v);
		return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
	}

	/**
	 * The stretch within {@code range} to your side that runs the way you face (within 22.5°, either way along it), the
	 * nearest if several; null if none. Its ends count {@code range} further on, so a corner or the end of the grid still
	 * finds it.
	 */
	public static @Nullable Near near(double x, double z, float yaw, double range) {
		double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
		Near best = null;
		for (Stretch s : STRETCHES) {
			double length = s.length();
			double ux = (s.x2() - s.x1()) / length, uz = (s.z2() - s.z1()) / length;
			double facing = fx * ux + fz * uz;
			if (Math.abs(facing) < ALIGNED) continue;
			double along = (x - s.x1()) * ux + (z - s.z1()) * uz;
			if (along < -range || along > length + range) continue;
			double off = (x - s.x1()) * -uz + (z - s.z1()) * ux;
			if (Math.abs(off) > range || best != null && Math.abs(off) >= Math.abs(best.off())) continue;
			double way = Math.signum(facing);
			float laneYaw = (float) Math.toDegrees(Math.atan2(-ux * way, uz * way));
			best = new Near(s, laneYaw, s.x1() + ux * along, s.z1() + uz * along, off);
		}
		return best;
	}

	// ---- routes ------------------------------------------------------------------------------------------------------

	/** One leg of a route: along {@code stretch} from one point on it to another. */
	public record Leg(Stretch stretch, double fromX, double fromZ, double toX, double toZ) {
		public double length() {
			return Math.hypot(toX - fromX, toZ - fromZ);
		}

		/** Minecraft's yaw for the way the leg runs. */
		public float yaw() {
			return (float) Math.toDegrees(Math.atan2(-(toX - fromX), toZ - fromZ));
		}
	}

	/** Where two stretches cross, and how far along each. */
	private record Crossing(double x, double z) {
	}

	/** Every crossing, per stretch, sorted along it: the network as a graph. Worked out once. */
	private static volatile List<List<double[]>> crossings;

	/**
	 * A route over the network from {@code (x, z)} (on or beside a highway, within {@code range}) to the point on it
	 * nearest {@code (toX, toZ)}: the shortest by distance flown, its legs one per highway (consecutive stretches of one
	 * highway, a ring's corner say, are legs of their own). {@code avoid} says which parts can't be used (a blocked
	 * stretch); null if you aren't by a highway or there's no way. An empty route: you're already at the nearest point.
	 */
	public static @Nullable List<Leg> route(double x, double z, double toX, double toZ, double range, Avoid avoid) {
		Stretch from = nearestStretch(x, z, range);
		if (from == null) return null;
		Stretch to = nearestStretch(toX, toZ, Double.MAX_VALUE);
		if (to == null) return null;
		double[] start = project(from, x, z), goal = project(to, toX, toZ);
		List<List<double[]>> graph = graph();
		// Nodes: every crossing on every stretch, plus the start and goal points, keyed by stretch and position along it.
		int n = STRETCHES.size();
		List<List<double[]>> points = new ArrayList<>(n);
		for (int i = 0; i < n; i++) points.add(new ArrayList<>(graph.get(i)));
		int si = STRETCHES.indexOf(from), gi = STRETCHES.indexOf(to);
		double[] startNode = {start[0], start[1], start[2], -1}, goalNode = {goal[0], goal[1], goal[2], -2};
		points.get(si).add(startNode);
		points.get(gi).add(goalNode);
		for (List<double[]> p : points) p.sort((a, b) -> Double.compare(a[2], b[2]));
		// Dijkstra over (stretch, index) nodes; a crossing joins the two stretches through it at no cost.
		java.util.Map<String, Double> dist = new java.util.HashMap<>();
		java.util.Map<String, String> prev = new java.util.HashMap<>();
		java.util.PriorityQueue<Object[]> queue = new java.util.PriorityQueue<>((a, b) -> Double.compare((double) a[0], (double) b[0]));
		String startKey = key(si, points.get(si).indexOf(startNode));
		dist.put(startKey, 0d);
		queue.add(new Object[]{0d, si, points.get(si).indexOf(startNode)});
		String goalKey = key(gi, points.get(gi).indexOf(goalNode));
		while (!queue.isEmpty()) {
			Object[] head = queue.poll();
			double d = (double) head[0];
			int s = (int) head[1], i = (int) head[2];
			String k = key(s, i);
			if (d > dist.getOrDefault(k, Double.MAX_VALUE)) continue;
			if (k.equals(goalKey)) break;
			List<double[]> along = points.get(s);
			double[] here = along.get(i);
			for (int j : new int[]{i - 1, i + 1}) {
				if (j < 0 || j >= along.size()) continue;
				double[] next = along.get(j);
				if (avoid.blocks(STRETCHES.get(s), Math.min(here[2], next[2]), Math.max(here[2], next[2]))) continue;
				relax(dist, prev, queue, k, s, j, d + Math.abs(next[2] - here[2]));
			}
			// Through a crossing onto the other stretch.
			if (here[3] >= 0) {
				int other = (int) here[3];
				List<double[]> theirs = points.get(other);
				for (int j = 0; j < theirs.size(); j++) {
					double[] c = theirs.get(j);
					if (c[3] == s && Math.abs(c[0] - here[0]) < 1e-6 && Math.abs(c[1] - here[1]) < 1e-6) relax(dist, prev, queue, k, other, j, d);
				}
			}
		}
		if (!dist.containsKey(goalKey)) return null;
		// Back from the goal: the points visited, then merged into legs per stretch.
		List<int[]> path = new ArrayList<>();
		for (String k = goalKey; k != null; k = prev.get(k)) {
			String[] parts = k.split(":");
			path.addFirst(new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1])});
		}
		List<Leg> legs = new ArrayList<>();
		int i = 0;
		while (i < path.size()) {
			int s = path.get(i)[0];
			int j = i;
			while (j + 1 < path.size() && path.get(j + 1)[0] == s) j++;
			double[] a = points.get(s).get(path.get(i)[1]), b = points.get(s).get(path.get(j)[1]);
			if (Math.hypot(b[0] - a[0], b[1] - a[1]) > 1e-6) {
				Leg leg = new Leg(STRETCHES.get(s), a[0], a[1], b[0], b[1]);
				// Straight on into the next highway (+X into -X through 0 0): one leg, no stop to turn.
				Leg last = legs.isEmpty() ? null : legs.getLast();
				if (last != null && Math.abs(Mth.wrapDegrees(last.yaw() - leg.yaw())) < 0.5) legs.set(legs.size() - 1, new Leg(last.stretch(), last.fromX(), last.fromZ(), leg.toX(), leg.toZ()));
				else legs.add(leg);
			}
			i = j + 1;
		}
		return legs;
	}

	/** Parts of the network a route may not use. */
	public interface Avoid {
		Avoid NOTHING = (stretch, from, to) -> false;

		/** Whether the part of {@code stretch} from {@code from} to {@code to} blocks along it (from its first end) can't be used. */
		boolean blocks(Stretch stretch, double from, double to);
	}

	private static void relax(java.util.Map<String, Double> dist, java.util.Map<String, String> prev, java.util.PriorityQueue<Object[]> queue,
	                          String from, int s, int i, double d) {
		String k = key(s, i);
		if (d >= dist.getOrDefault(k, Double.MAX_VALUE)) return;
		dist.put(k, d);
		prev.put(k, from);
		queue.add(new Object[]{d, s, i});
	}

	private static String key(int stretch, int index) {
		return stretch + ":" + index;
	}

	/** The stretch nearest {@code (x, z)}, whichever way it runs, within {@code range}; null if none. */
	public static @Nullable Stretch nearestStretch(double x, double z, double range) {
		Stretch best = null;
		double bestOff = range;
		for (Stretch s : STRETCHES) {
			double[] p = project(s, x, z);
			double off = Math.hypot(x - p[0], z - p[1]);
			if (off <= bestOff) {
				bestOff = off;
				best = s;
			}
		}
		return best;
	}

	/** The point on {@code s} nearest {@code (x, z)} (clamped to its ends): x, z, and how far along it from its first end. */
	private static double[] project(Stretch s, double x, double z) {
		double length = s.length();
		double ux = (s.x2() - s.x1()) / length, uz = (s.z2() - s.z1()) / length;
		double along = Math.clamp((x - s.x1()) * ux + (z - s.z1()) * uz, 0, length);
		return new double[]{s.x1() + ux * along, s.z1() + uz * along, along};
	}

	/** Per stretch, its crossings with the others: x, z, how far along it, and the other stretch's index. */
	private static List<List<double[]>> graph() {
		List<List<double[]>> g = crossings;
		if (g != null) return g;
		int n = STRETCHES.size();
		List<List<double[]>> built = new ArrayList<>(n);
		for (int i = 0; i < n; i++) built.add(new ArrayList<>());
		for (int i = 0; i < n; i++) {
			for (int j = i + 1; j < n; j++) {
				Crossing c = cross(STRETCHES.get(i), STRETCHES.get(j));
				if (c == null) continue;
				built.get(i).add(new double[]{c.x(), c.z(), project(STRETCHES.get(i), c.x(), c.z())[2], j});
				built.get(j).add(new double[]{c.x(), c.z(), project(STRETCHES.get(j), c.x(), c.z())[2], i});
			}
		}
		crossings = built;
		return built;
	}

	/** Where {@code a} and {@code b} cross (their ends included, a hair's slack), or null if they don't. */
	private static @Nullable Crossing cross(Stretch a, Stretch b) {
		double ax = a.x2() - a.x1(), az = a.z2() - a.z1(), bx = b.x2() - b.x1(), bz = b.z2() - b.z1();
		double denom = ax * bz - az * bx;
		if (Math.abs(denom) < 1e-9) return null;
		double t = ((b.x1() - a.x1()) * bz - (b.z1() - a.z1()) * bx) / denom;
		double u = ((b.x1() - a.x1()) * az - (b.z1() - a.z1()) * ax) / denom;
		double slack = 1e-6;
		if (t < -slack || t > 1 + slack || u < -slack || u > 1 + slack) return null;
		return new Crossing(a.x1() + ax * t, a.z1() + az * t);
	}

	// ---- blocked reports -----------------------------------------------------------------------------------------------

	/**
	 * netherhighways.org's reports of blocked stretches (traps, griefed), for routes to go round: asked for only when a
	 * route is planned with Recast's Blocked Reports on, and kept {@link #KEEP_MS}. Only the axis highways' and
	 * diagonals' are read, their positions being distances out along them; a report on a ring or diamond is left out.
	 */
	public static final class Reports {
		private static final String URL = "https://netherhighways.org/api/segments";
		private static final long KEEP_MS = 5 * 60_000;
		/** Slack either side of a reported stretch. */
		private static final double MARGIN = 2;

		/** A blocked stretch: the highway's name as ours are named, and from how far out along it to how far. */
		public record Blocked(String highway, double from, double to) {
		}

		private static volatile List<Blocked> blocked = List.of();
		private static volatile long fetchedMs = Long.MIN_VALUE / 2;
		private static volatile boolean fetching;

		private Reports() {
		}

		/** Asks for the reports again if the last answer is older than {@link #KEEP_MS} (or there's none); runs in the background. */
		public static void refresh() {
			if (fetching || System.currentTimeMillis() - fetchedMs < KEEP_MS) return;
			fetching = true;
			Http.getJson(URL).whenComplete((json, error) -> {
				if (error == null) {
					blocked = parse(json);
					fetchedMs = System.currentTimeMillis();
				}
				fetching = false;
			});
		}

		/** Whether an answer has come in. */
		public static boolean known() {
			return System.currentTimeMillis() - fetchedMs < 4 * KEEP_MS;
		}

		public static List<Blocked> parse(JsonElement json) {
			List<Blocked> found = new ArrayList<>();
			if (json == null || !json.isJsonArray()) return found;
			for (JsonElement e : json.getAsJsonArray()) {
				if (!e.isJsonObject()) continue;
				JsonObject o = e.getAsJsonObject();
				if (!o.has("status") || !"blocked".equals(o.get("status").getAsString()) || !o.has("highway_id")) continue;
				String id = o.get("highway_id").getAsString();
				String name = switch (id) {
					case "+X", "-X", "+Z", "-Z" -> id;
					case "NE", "NW", "SE", "SW" -> id + " Diagonal";
					default -> null;
				};
				if (name == null || !o.has("coord_from") || !o.has("coord_to")) continue;
				double scale = name.endsWith("Diagonal") ? Math.sqrt(2) : 1;
				double from = Math.abs(o.get("coord_from").getAsDouble()) * scale, to = Math.abs(o.get("coord_to").getAsDouble()) * scale;
				found.add(new Blocked(name, Math.min(from, to), Math.max(from, to)));
			}
			return List.copyOf(found);
		}

		/** The reported stretches as something a route can't use. */
		public static Avoid avoid() {
			List<Blocked> now = blocked;
			if (now.isEmpty()) return Avoid.NOTHING;
			return (stretch, from, to) -> {
				for (Blocked b : now) {
					if (b.highway().equals(stretch.highway().name()) && from < b.to() + MARGIN && to > b.from() - MARGIN) return true;
				}
				return false;
			};
		}
	}

	/** The stretches of the highway called {@code name}, for tests and lookups. */
	public static List<Stretch> named(String name) {
		return STRETCHES.stream().filter(s -> s.highway().name().equals(name)).toList();
	}

	/**
	 * Hosts the network counts on besides 2b2t, and there in any dimension, comma-separated in
	 * {@code -Dmyriad.highwayHosts}: the dev client passes the Grim test server's, whose highways are built in the
	 * overworld.
	 */
	private static final List<String> TEST_HOSTS = Arrays.stream(System.getProperty("myriad.highwayHosts", "").split("\\s*,\\s*"))
		.filter(h -> !h.isBlank()).toList();

	/** Whether the network is the one where you are: 2b2t's Nether (or a test host). */
	public static boolean here() {
		var level = Minecraft.getInstance().level;
		if (level == null) return false;
		if (TEST_HOSTS.stream().anyMatch(h -> Myriad.server().onHost(h))) return true;
		return Myriad.server().onHost("2b2t.org") && level.dimension() == Level.NETHER;
	}
}
