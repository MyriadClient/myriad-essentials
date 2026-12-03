package dev.myriadclient.essentials.modules.world.highway;

/**
 * A straight highway's lane: the way it runs (one of the eight compass ways, as a step {@code dx}, {@code dz} of -1, 0 or
 * 1), the height of its floor, and the rows of blocks across it its floor takes, {@code lo} to {@code hi}.
 * <p>
 * Rows across are counted in block coordinates: a block's z along x, its x along z, x - z on a diagonal running with
 * x = z, and x + z on one running with x = -z. A diagonal's rows touch only at their corners, a block's width apart on
 * the slant (0.7 of a block), so a diagonal takes {@code 2 × width + 1} rows for about the room to walk an axis highway
 * of {@code width} blocks gives (9 rows for 4).
 */
public record Lane(int dx, int dz, int lo, int hi, int floorY) {
	public Lane {
		if (dx < -1 || dx > 1 || dz < -1 || dz > 1 || dx == 0 && dz == 0) throw new IllegalArgumentException("not a compass way: " + dx + ", " + dz);
		if (lo > hi) throw new IllegalArgumentException("no rows: " + lo + " to " + hi);
	}

	/**
	 * The lane running {@code dx}, {@code dz} whose floor is {@code width} wide (on a diagonal, {@code 2 × width + 1} rows)
	 * with its middle as near the point {@code x}, {@code z} as the rows allow: an even number of rows has its middle on
	 * the edge between two blocks, the nearest one; an odd number on the middle of the block the point is in.
	 */
	public static Lane centred(int dx, int dz, double x, double z, int width, int floorY) {
		boolean diagonal = dx != 0 && dz != 0;
		int rows = diagonal ? 2 * width + 1 : width;
		Lane unit = new Lane(dx, dz, 0, 0, floorY);
		double value = unit.rowValue(x, z);
		int lo;
		if (rows % 2 == 0) {
			// The edge nearest the point: between rows c - 1 and c.
			int c = (int) Math.round(value + 0.5);
			lo = c - rows / 2;
		} else {
			lo = (int) Math.round(value) - (rows - 1) / 2;
		}
		return new Lane(dx, dz, lo, lo + rows - 1, floorY);
	}

	/** This lane with its floor in rows {@code lo} to {@code hi}. */
	public Lane withRows(int lo, int hi) {
		return new Lane(dx, dz, lo, hi, floorY);
	}

	/** Whether it runs diagonally. */
	public boolean diagonal() {
		return dx != 0 && dz != 0;
	}

	/** How many rows the floor takes. */
	public int rows() {
		return hi - lo + 1;
	}

	/** The row across that block {@code x}, {@code z} is in. */
	public int row(int x, int z) {
		if (dz == 0) return z;
		if (dx == 0) return x;
		return dx == dz ? x - z : x + z;
	}

	/**
	 * Where a point is across the lane, as a row: a whole number at the middle of that row's blocks (so row {@code r}'s
	 * blocks are at {@code r}, the edge between two rows half way).
	 */
	public double rowValue(double x, double z) {
		if (dz == 0) return z - 0.5;
		if (dx == 0) return x - 0.5;
		return dx == dz ? x - z : x + z - 1;
	}

	/** How far a point is along the lane, in blocks, from the line through 0 0 square to it. */
	public double along(double x, double z) {
		return (dx * x + dz * z) / Math.hypot(dx, dz);
	}

	/** How far along block {@code x}, {@code z}'s middle is. */
	public double along(int x, int z) {
		return along(x + 0.5, z + 0.5);
	}

	/** The middle of the floor across, as a row value (see {@link #rowValue}). */
	public double middle() {
		return (lo + hi) / 2.0;
	}

	/** How far a point is to the side of the floor's middle, in blocks; positive towards the higher rows. */
	public double offMiddle(double x, double z) {
		return (rowValue(x, z) - middle()) / rowStep();
	}

	/** The distance in blocks between neighbouring rows' middles: 1, or 0.7 on a diagonal. */
	public double rowStep() {
		return diagonal() ? Math.sqrt(2) : 1;
	}

	/** The point on the floor's middle line {@code along} blocks along: {x, z}. */
	public double[] middlePoint(double along) {
		double len = Math.hypot(dx, dz);
		double ux = dx / len, uz = dz / len;
		// Towards the higher rows, a block's worth of row value long: (gx, gz) with rowValue growing by |g|² along it.
		double gx, gz, r0;
		if (dz == 0) {
			gx = 0;
			gz = 1;
			r0 = -0.5;
		} else if (dx == 0) {
			gx = 1;
			gz = 0;
			r0 = -0.5;
		} else if (dx == dz) {
			gx = 1;
			gz = -1;
			r0 = 0;
		} else {
			gx = 1;
			gz = 1;
			r0 = -1;
		}
		double k = (middle() - r0) / (gx * gx + gz * gz);
		return new double[]{along * ux + k * gx, along * uz + k * gz};
	}

	/** Minecraft's yaw for the way it runs. */
	public float yaw() {
		return (float) Math.toDegrees(Math.atan2(-dx, dz));
	}

	/** The compass step nearest {@code yaw} (Minecraft's), rounded to 45°: {dx, dz}. */
	public static int[] step(float yaw) {
		double r = Math.toRadians(Math.round(yaw / 45.0) * 45.0);
		return new int[]{(int) Math.round(-Math.sin(r)), (int) Math.round(Math.cos(r))};
	}

	/** Calls {@code cell} for each block whose row is in {@code fromRow} to {@code toRow} and whose middle is {@code from} to {@code to} blocks along. */
	public void forEachCell(double from, double to, int fromRow, int toRow, CellConsumer cell) {
		double[] a = middlePoint(from), b = middlePoint(to);
		double reach = Math.max(Math.abs(fromRow - middle()), Math.abs(toRow - middle())) * rowStep() + 2;
		int minX = (int) Math.floor(Math.min(a[0], b[0]) - reach), maxX = (int) Math.ceil(Math.max(a[0], b[0]) + reach);
		int minZ = (int) Math.floor(Math.min(a[1], b[1]) - reach), maxZ = (int) Math.ceil(Math.max(a[1], b[1]) + reach);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				int r = row(x, z);
				if (r < fromRow || r > toRow) continue;
				double s = along(x, z);
				if (s >= from && s <= to) cell.accept(x, z, r, s);
			}
		}
	}

	/** A block of the lane: its x and z, row, and how far along its middle is. */
	@FunctionalInterface
	public interface CellConsumer {
		void accept(int x, int z, int row, double along);
	}
}
