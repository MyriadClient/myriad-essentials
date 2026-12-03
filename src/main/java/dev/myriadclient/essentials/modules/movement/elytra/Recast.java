package dev.myriadclient.essentials.modules.movement.elytra;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.build.Target;
import dev.myriadclient.api.elytra.ChestSwap;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.InputEvent;
import dev.myriadclient.api.event.events.PacketEvent;
import dev.myriadclient.api.hook.Hook;
import dev.myriadclient.api.integration.Baritone;
import dev.myriadclient.api.job.Job;
import dev.myriadclient.api.job.JobContext;
import dev.myriadclient.api.job.Progress;
import dev.myriadclient.api.job.Step;
import dev.myriadclient.api.job.Why;
import dev.myriadclient.api.network.Packets;
import dev.myriadclient.api.player.Interactions;
import dev.myriadclient.api.service.AntiCheat;
import dev.myriadclient.api.service.Breaking;
import dev.myriadclient.api.service.Notifications;
import dev.myriadclient.api.service.Placement;
import dev.myriadclient.api.service.Rotations;
import dev.myriadclient.api.map.Waypoint;
import dev.myriadclient.essentials.util.Highways;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.ChoiceSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.essentials.modules.automation.AutoEat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleSupplier;
import java.util.function.Predicate;

/**
 * Bounces along a highway along the ground, on an elytra. It jumps each time you touch down and keeps you on the
 * nearest 45° lane. The client keeps gliding through each ground touch instead of letting the elytra close; the server
 * still closes it on landing, so it's reopened (one packet) once you're back in the air, but your own physics never
 * drop to walking while that round trip happens. Jump is only pressed on the ticks you're on the ground and forward is
 * never pressed (strict anticheats check both against the glide); sprint stays on so every jump still adds its boost,
 * and you can use your inventory while it bounces (clicks go through sprinting; where Grim also judges held keys,
 * sprint lets go for a tick in the air for them). The pitch dives while you're rising and levels out as you fall, which
 * turns each bounce into the most forward speed; it only goes to the server and the flight physics, so you can look
 * around freely. The server stops the glide at each landing; the answers to Grim's pings from then on are held back
 * until you're in the air again (see GlideHold), so Grim keeps expecting the glide the client keeps up, and the elytra
 * is opened again (with a jump press, as vanilla does) right after they're sent. The server's glide restarts every hop,
 * so on vanilla servers the elytra doesn't wear. 2b2t counts every tick the server glides you, however short each
 * glide: with No Durability the chestplate stays on through each hop and the elytra only goes on for the moment of the
 * start, so the server barely glides at all (paused while you eat).
 * <p>
 * The highway is fixed when you turn it on (where you face, rounded as Elytra Fly's Snap says: the nearest 45° by
 * default; through the middle of the block you stand on), so looking around never steers; drifting off that line turns
 * the flight a little back onto it. Far enough ahead to stop in time (it grows with your speed) it watches for anything
 * in the way: a block (an ender chest, a portal, a wall), chunks that haven't loaded, and where the hops ahead come
 * down, a hole (two blocks deep) or a ceiling low enough for the jump to hit; one the hops pass over isn't in the way.
 * It then stops jumping and lands, as you would, and Obstacles decides what happens next. Clear hands over to Baritone,
 * with a goal at the first clear spot past it, which gets you there however it can (walking round, mining, placing,
 * never through a nether portal: standing in one, you're walked out of it first); once you're there you face along the
 * lane again and bouncing goes on, and if Baritone can't get there the lane counts as blocked. Without Baritone, Clear
 * mines through blocks and fills holes itself, placing blocks only at floor level, never above your feet. Stop stops
 * there. It also notices when it's stuck, or the server keeps setting you back, and doesn't keep trying. The lane's
 * height is kept from where you first stand: off the line or below it (a fall off the highway), Baritone walks you back
 * onto it before bouncing on. When the way can't be cleared, If Blocked waits there or disconnects.
 * <p>
 * On 2b2t's Nether highways ({@link Highways}, as netherhighways.org maps them), Highway Snap puts the lane down the
 * middle of the highway you start on or beside that runs the way you face, its floor found where the network has it;
 * off, the lane is yours on any flat run. Route To flies to a waypoint over the network: a route from where you are to
 * where the network comes nearest it, each leg a lane, stopped for at its end like anything ahead and walked the rest,
 * then the next leg's lane from the crossing; at the end On Arrival waits or disconnects. Blocked Reports has routes
 * go round stretches the map reports blocked.
 * <p>
 * Ground Terrain is for land that isn't flat: it steers where you look, with no lane or lane height, and follows the
 * ground. A step up of up to a block is hopped up, the hop rising without its dive until you're over the step's top
 * and timed (a tick held back where needed) so it reaches the face high enough; a drop of up to two is glided down.
 * Anything higher, something in the way at head height, water or lava, or a deeper drop stops it, landing in front:
 * it clears nothing there, and bounces on once you look somewhere clear.
 * <p>
 * For addon developers: each tick of a bounce goes through the {@link #HOP} hook, which can change the pitch and yaw it
 * flies, whether it jumps and when the glide starts; {@link #PASS_THROUGH} says which blocks don't count as in its way.
 *
 * <pre>{@code
 * ctx.hook(Recast.HOP)
 *     .named("Steady pitch")
 *     .handle(call -> call.input().withPitch(40));
 * }</pre>
 */
public class Recast extends GlideMode {
	/**
	 * One tick of a bounce, for {@link #HOP}: on the ground (for how many ticks) or in the air (for how many), the
	 * floor's height, the way the lane runs, whether it follows terrain; and what Recast does with it: the pitch it flies,
	 * whether it jumps (on the ground), whether each glide starts on the hop's last tick in the air, swapping nothing,
	 * instead of as it rises (with No Durability's chestplate swaps), and the yaw it flies (the lane's, turned a little
	 * back towards its line when you've drifted; a hook that sets NaN gets that steered yaw back).
	 */
	public record Hop(boolean onGround, int groundTicks, int airTicks, double floorY, Vec3 lane, boolean terrain, float pitch,
					  boolean jump, boolean lateStart, float yaw) {
		public Hop withPitch(float pitch) {
			return new Hop(onGround, groundTicks, airTicks, floorY, lane, terrain, pitch, jump, lateStart, yaw);
		}

		public Hop withJump(boolean jump) {
			return new Hop(onGround, groundTicks, airTicks, floorY, lane, terrain, pitch, jump, lateStart, yaw);
		}

		public Hop withLateStart(boolean lateStart) {
			return new Hop(onGround, groundTicks, airTicks, floorY, lane, terrain, pitch, jump, lateStart, yaw);
		}

		public Hop withYaw(float yaw) {
			return new Hop(onGround, groundTicks, airTicks, floorY, lane, terrain, pitch, jump, lateStart, yaw);
		}
	}

	/** How Recast flies a tick of its bounce: the input is its own plan, the caller is Recast. */
	public static final Hook<Hop, Hop> HOP = Hook.of("myriad-essentials:recast_hop", "Recast hop",
		"How Recast flies each tick of a bounce: its pitch and yaw, whether it jumps, when the glide starts.");

	/** Whether Recast looks through the block at a position when it checks the way ahead (default: no). */
	public static final Hook<BlockPos, Boolean> PASS_THROUGH = Hook.of("myriad-essentials:recast_pass_through", "Recast pass-through",
		"Blocks Recast doesn't count as in its way.");

	public enum Obstacles {
		CLEAR, STOP
	}

	public enum IfBlocked {
		WAIT, DISCONNECT
	}

	public enum OnArrival {
		WAIT, DISCONNECT
	}

	public enum Ground {
		HIGHWAY, TERRAIN
	}

	public enum Line {
		MIDDLE, BETWEEN_BLOCKS
	}

	private final EnumSetting<Ground> ground = sgGeneral.oneOf("Ground", Ground.HIGHWAY)
		.description("Highway: a lane fixed as you turn it on, kept at its height, stopping at any block or hole in it to clear it. Terrain: steers where you look and follows the ground, hopping up steps of a block, stopping at anything higher, water, or a drop of more than two.")
		.visible(this::chosen).build();
	private final EnumSetting<Obstacles> obstacles = sgGeneral.oneOf("Obstacles", Obstacles.CLEAR)
		.description("Clear: Baritone takes you past (walking round, mining or placing), or without it, mines through blocks and fills holes at floor level. Stop: stop at them.")
		.visible(() -> chosen() && !terrain()).build();
	private final EnumSetting<IfBlocked> ifBlocked = sgGeneral.oneOf("If Blocked", IfBlocked.WAIT)
		.description("When the way can't be cleared (with Stop, anything in the lane): wait there, or disconnect.").visible(() -> chosen() && !terrain()).build();
	private final EnumSetting<Line> line = sgGeneral.oneOf("Line", Line.MIDDLE)
		.description("Where across the highway the lane runs. Middle: through the middle of the blocks you start on. Between Blocks: along the edge between two of them (on the side you stand), your feet over both, so a hole one block wide in either doesn't get in the way.")
		.visible(() -> chosen() && !terrain()).build();
	private final BoolSetting highwaySnap = sgGeneral.bool("Highway Snap")
		.description("On 2b2t's Nether highways (the network netherhighways.org maps): when you turn it on beside or on one, the lane goes down the middle of that highway, the way it runs, rather than through the block you stand on. Off: the lane is yours on any flat run.")
		.defaultValue(true).visible(() -> chosen() && !terrain()).build();
	private final ChoiceSetting routeTo = sgGeneral.choice("Route To", Recast::routeChoices)
		.description("On 2b2t's Nether highways: one of your map's waypoints (Xaero's Minimap) to go to over the highway network, turning at its crossings, as far as where the network comes nearest it. An Overworld waypoint counts where it is in the Nether. Back to None once you arrive. None: the lane you face.")
		.defaultValue(NO_ROUTE).visible(() -> chosen() && !terrain()).build();
	private final EnumSetting<OnArrival> onArrival = sgGeneral.oneOf("On Arrival", OnArrival.WAIT)
		.description("At the end of a route: wait there, or disconnect.").visible(() -> chosen() && !terrain() && routing()).build();
	private final BoolSetting blockedReports = sgGeneral.bool("Blocked Reports")
		.description("Routes go round stretches of the axis highways and diagonals that netherhighways.org's map reports blocked (traps, griefed). Asks that site for its reports when a route is planned, at most every five minutes.")
		.defaultValue(false).visible(() -> chosen() && !terrain() && routing()).build();
	private final BoolSetting steerRound = sgGeneral.bool("Steer Round")
		.description("Turn aside mid-bounce round a block or a hole in the lane that has room beside it (inside a highway's rails), and back onto the lane after it, instead of stopping for it.")
		.defaultValue(true).visible(() -> chosen() && !terrain()).build();

	/** Route To's first choice: no route. (An empty value, as older configs kept it, means the same.) */
	private static final String NO_ROUTE = "None";

	/** Route To's choices: None, then your map's waypoints for this server, this dimension's first. */
	private static List<String> routeChoices() {
		List<String> names = new ArrayList<>();
		names.add(NO_ROUTE);
		Myriad.maps().waypoints().stream().map(Waypoint::name).filter(n -> !n.equalsIgnoreCase(NO_ROUTE)).distinct().forEach(names::add);
		return names;
	}

	/** Whether Route To names a waypoint. */
	private boolean routing() {
		String name = routeTo.get();
		return !name.isBlank() && !name.equals(NO_ROUTE);
	}

	private enum State {
		IDLE, BOUNCING, BRAKING, WALKING, MINING, PATHING, WAITING, BLOCKED, UNDER, FILLING, HUNGRY
	}

	/**
	 * What's ahead in the lane, and how far along it. CEILING: too low to hop under, but room to walk. TURN: the end of a
	 * route's leg, a crossing to turn at (or the route's end). END: where a lane another module lent stops (see
	 * {@link Lent}).
	 */
	private enum Hazard {
		BLOCKS, CEILING, HOLE, UNLOADED, STUCK, OFF_LANE, TURN, END
	}

	/**
	 * A lane another module lends Recast for a bounce (see {@link ElytraFly#bounceAlong}): along {@code yaw} through
	 * {@code origin}, stopping short of {@code stopAt} blocks along it from there (asked each tick; +infinity for nowhere
	 * yet). Flown on a highway whatever Ground says, with no route; nothing in it is cleared and Baritone isn't asked.
	 */
	record Lent(float yaw, Vec3 origin, DoubleSupplier stopAt) {
	}

	private record Obstruction(Hazard hazard, double distance, List<BlockPos> blocks) {
	}

	/** On terrain: the first step up ahead, how far along and how far above the floor its top is. */
	private record Rise(double distance, double height) {
	}

	/** Dive while vertical speed is above this, level out below it. */
	private static final double DIVE_UNTIL_Y = -0.2;
	/**
	 * How far ahead the lane is watched, in blocks, plus this many ticks of travel at the current speed. A hop
	 * is about 9 ticks in the air, and stopping takes the rest of the hop and a few ticks of sliding once you land.
	 */
	private static final double LOOK_AHEAD = 4, LOOK_AHEAD_TICKS = 14;
	/**
	 * Once stopped, bouncing only starts again with this much clear: what it watches at a usual bounce's speed
	 * (2 blocks a tick), so it doesn't hop, see the obstacle again and stop, over and over, on the way up to it.
	 */
	private static final double RESUME_LOOK_AHEAD = LOOK_AHEAD + 2 * LOOK_AHEAD_TICKS;
	/** How far apart the swept hitboxes are along the lane (each also covers the step to the next). */
	private static final double SWEEP_STEP = 0.5;
	/** What counts as in the way above the floor starts this high: carpets and snow layers don't. */
	private static final double FLOOR_CLEARANCE = 0.2;
	/**
	 * A standing player's height, and the top of a hop: you rise standing for the jump's tick and the next two, until the
	 * glide starts again (to 0.75 up, a head at 2.55; the climb is the same at any speed), then glide 0.6 tall,
	 * well below a standing head. So a ceiling between the two can be walked under, and only gets in the way of the
	 * start of a hop: from where it takes off, for {@link #RISE_TICKS} of travel.
	 */
	private static final double STAND_HEIGHT = 1.8, JUMP_TOP = 2.6;
	private static final int RISE_TICKS = 3;
	/**
	 * Where the hops ahead come down is known to within this much, and they come down up to this share of how far ahead
	 * it is further on (about 2% in tests: the hops' speed grows a little faster than counted).
	 */
	private static final double TOUCHDOWN_MARGIN = 0.5, TOUCHDOWN_ERROR = 0.04;
	/** Your speed through the air keeps this much of itself each tick. */
	private static final double GLIDE_DRAG = 0.99;
	/** A jump's vertical speed. */
	private static final double JUMP_POWER = 0.42;
	/**
	 * A stop ends this far short of what it stops for, or of chunks that haven't loaded; and slides on after landing
	 * this many ticks of the speed it came down at (about 2.8, measured from 45 b/s: the first tick on the ground keeps
	 * most of it).
	 */
	private static final double STAND_OFF = 3, UNLOADED_STAND_OFF = 6, SLIDE_TICKS = 4;
	/** The same for a stop that chunks may yet call off: as late as it's safe, so they get the longest to arrive. */
	private static final double CHUNK_STOP_OFF = 3, CHUNK_SLIDE_TICKS = 3;
	/** Ticks of speed added to a stop's length for a hole, for a hop that goes further than expected. */
	private static final double STOP_MARGIN_TICKS = 2;
	/**
	 * Chunks ahead: how far to count them, the ticks of flight (this hop and a stop from the next) and the road beyond
	 * them to keep.
	 */
	private static final double ROAD_MAX = 192, ROAD_STOP_TICKS = 15, ROAD_CUSHION = 14;
	/** The most extra ticks a landing stays on the ground, and how many ticks of travel short of the road each costs. */
	private static final int PACE_MAX_TICKS = 3;
	private static final double PACE_TICKS_SHORT = 4;
	/** The longest gap along the lane (under the whole hitbox) a hop's timing is trusted to clear, in blocks. */
	private static final double SHORT_GAP = 2;
	/**
	 * How fast the server is sending the road: the end of what's loaded, sampled this often over this long (ticks), and not
	 * judged from less than the third; how far past that speed still counts as keeping up (blocks a tick), and the extra
	 * ticks on the ground each block a tick of outrunning it costs.
	 */
	private static final int ROAD_SAMPLE_TICKS = 4, ROAD_WINDOW_TICKS = 50, ROAD_MIN_SPAN_TICKS = 24;
	private static final double ROAD_SPEED_MARGIN = 0.25, PACE_TICKS_OVER = 2;
	/** How far to look for a way out of a nether portal you stand in, in blocks. */
	private static final double PORTAL_EXIT = 3;
	/**
	 * Stopped, and setting off again, where the hops will come down isn't known (the first are short, and how short
	 * isn't known well): within this many blocks they can come down, and rise, anywhere; past it, nothing counts yet.
	 */
	private static final double START_SPAN = 16;
	/** Past a low ceiling, how much further a wall or a hole still counts as the thing to deal with first. */
	private static final double UNDER_LOOK_AHEAD = 4;
	/** Ticks to stop after the server snaps you back; and how many snaps within the window mean it's stuck. */
	private static final int FLAG_PAUSE = 5, SETBACK_LIMIT = 3, SETBACK_WINDOW = 100;
	/** Less than this far along the lane in this many ticks of trying means stuck. */
	private static final double STUCK_PROGRESS = 1.5;
	private static final int STUCK_TICKS = 40;
	/**
	 * keeping to the line: the sideways speed asked for per block off it (blocks a tick), its most, how hard it
	 * damps the sideways speed you have, and the most the flight turns away from the lane, in degrees.
	 */
	private static final double STEER_GAIN = 0.15, STEER_MAX_SPEED = 0.25, STEER_DAMPING = 1.5;
	private static final float STEER_MAX_TURN = 10;
	/**
	 * Steering round something (see {@link Round}), or this far off the line: steering the same, quicker and steadier.
	 * The way round is checked for the whole hitbox and this much more each side, and for steering this far either side
	 * of it (beside something on a diagonal, between it and a rail, there can be only a quarter of a block to spare);
	 * it's beside what it goes round from this far before it to this far after, eases across (and back) at this much a
	 * tick to the side, planned for at least this speed (the glide turns your speed only a tenth of the way to where
	 * you look each tick, so it can't be sudden: about 0.15 to 0.18 a tick across at most, measured; the most counted
	 * is this), and goes up to this far from the line, in steps of this; what's ahead is watched this far for it. With
	 * more in the way soon after, it stays at the side up to this much longer (in steps of this) rather than coming
	 * back between.
	 */
	private static final double ROUND_GAIN = 0.25, ROUND_MAX_SPEED = 0.5, ROUND_DAMPING = 2, ROUND_FROM = 1, ROUND_MARGIN = 0.05,
		ROUND_SLACK = 0.1, ROUND_CLEARANCE = 1.5, ROUND_EASE = 0.15, ROUND_MAX_ACROSS = 0.4, ROUND_MAX_HOLD = 24, ROUND_HOLD_STEP = 2, ROUND_PLAN_SPEED = 2.5, ROUND_MAX_SIDE = 3, ROUND_STEP = 0.05, ROUND_LOOK_AHEAD = 56;
	private static final float ROUND_MAX_TURN = 20;
	/** Going round a low ceiling, this much more each side: a near miss the glide never feels is a hit to a standing hitbox. */
	private static final double ROUND_CEILING_MARGIN = 0.3;
	/** Above this speed (blocks a tick), this much more room each side for every block a tick faster. */
	private static final double ROUND_FAST = 3, ROUND_FAST_MARGIN = 0.1;
	/** Fast, more room each side when planning a way round than it takes to keep to it: the room wanted grows with the speed. */
	private static final double ROUND_PLAN_ROOM = 0.15;
	/** Going along a rail: the room kept from it, how far beyond the hitbox it's looked for, and how high it has to reach. */
	private static final double ROUND_RAIL_ROOM = 0.02, ROUND_RAIL_PROBE = 0.1, ROUND_RAIL_HEIGHT = 0.5;
	/**
	 * Looking for a way round: how many ticks before it's needed, how far apart the sides that get the full look, and
	 * how many.
	 */
	private static final double ROUND_PLAN_EARLY = 4, ROUND_TRY_STEP = 0.2, ROUND_STOP_TICKS = 16;
	/** Slower speeds a way round is tried at when none fits at yours: this share of it, twice; never below the last, b/t. */
	private static final double ROUND_SLOWER = 0.6, ROUND_SLOWEST = 0.8;
	private static final int ROUND_MAX_TRIES = 6, ROUND_MAX_MORE = 3;
	/**
	 * How much larger the half of a move that goes first is made, so a slightly different glide doesn't swap them; and
	 * the most the yaw is turned for it, for a tick: enough to swap the halves while steering back to the line (about
	 * 13 degrees then), and only a tenth of a block sideways, where catching the rail stops that half of the move.
	 */
	private static final double CORNER_MARGIN = 0.01;
	private static final float CORNER_MAX_TURN = 4;
	/** With Baritone: this far off the line, walk back to it; and how far past an obstacle to look for room. */
	private static final double RECENTRE_DISTANCE = 3, PASS_SEARCH = 48;
	/**
	 * Highway Snap: how far to your side a highway is snapped to; how many blocks either side of its line its floor is
	 * looked for; and how far either way that floor may run before it counts as no edge (a crossing, an open plain).
	 */
	private static final double HIGHWAY_SNAP_RANGE = 8;
	private static final int SNAP_SLACK = 3, SNAP_HALF_WIDTH = 12;
	/**
	 * The lane lent for this flight (see {@link Lent}), else null; and whether it's over: once you stand, at its stop or
	 * for anything else that stopped the bounce (the lane is the other module's again then).
	 */
	private @Nullable Lent lent;
	private boolean lentStarted, lentOver;
	/** Route To: the route's legs (null when there's none), the one flown now, and whether its end has been reached. */
	private @Nullable List<Highways.Leg> route;
	private int leg;
	private boolean arrived;
	/** How near a leg's end you walk before turning onto the next. */
	private static final double TURN_REACH = 1;
	/** This far below the lane's height, standing, you've come off the highway. */
	private static final double LANE_DROP = 1.5;
	/** filling a hole: placing within this reach, and looking this far past the hole's edge for more of it. */
	private static final double PLACE_REACH = 4, HOLE_SPAN = 5;
	/** Within this of a block, mine it rather than walk closer. */
	private static final double MINE_REACH = 3.5;
	/**
	 * On terrain: the highest step hopped up (a block), the deepest drop bounced off (more would cost a fall), and the
	 * lowest rise that needs a hop at all (walking steps up anything lower).
	 */
	private static final double STEP_MAX = 1.05, DROP_MAX = 2, STEP_ASSIST = 0.6;
	/**
	 * On terrain: how far over a step's top the climb rises before diving again; an ordinary hop's length and the ticks
	 * a climbing hop stays over a block's height, about; and what a sprint jump adds to your speed, and a hop over it.
	 */
	private static final double CLIMB_MARGIN = 0.15, JUMP_PUSH = 0.2, HOP_GAIN = 0.19;
	private static final int HOP_TICKS = 10, CLIMB_TICKS = 11;
	/** On terrain, once stopped, how much clear ahead (where you look) starts the bounce again. */
	private static final double TERRAIN_RESUME = LOOK_AHEAD + 8;

	private State state = State.IDLE;
	/** On terrain: the step up ahead (see {@link #scanTerrain}), and how far you've come, for telling when you're stuck. */
	private @Nullable Rise rise;
	private double travelled;
	private @Nullable Vec3 lastPos;

	private boolean wantJump, wantForward, wantSneak;
	/** The lane's height, where you first stood (NaN until then). */
	private double laneY = Double.NaN;
	/** Baritone found no way past this obstacle; mine or fill instead until bouncing goes on. */
	private boolean baritoneFailed;
	/** The hand-off running is for being stuck, not for anything seen in the lane. */
	private boolean stuckHandoff;
	/** Where Baritone couldn't get you past being stuck, with the lane looking clear; ticks waited there. */
	private @Nullable Vec3 stuckAt;
	private int stuckWait;
	/** Setbacks during the hand-off since it last got closer. */
	private int pathSetbacks;
	private int pauseTicks;
	private double groundY;
	/** Ticks since you last touched the ground, and on the ground since you landed. */
	private int airTicks, groundTicks;
	/** Extra ticks on the ground this landing, to let the chunks ahead catch up (see {@link #paceTicks}). */
	private int paceTicks;
	/** The end of the loaded road along the lane, and the game time, oldest first (see {@link #roadSpeed}). */
	private final ArrayDeque<double[]> roadEnds = new ArrayDeque<>();
	/** This stop is for chunks that haven't come: if they do first, it's called off (see the tick). */
	private boolean brakingForChunks;
	/** The last hop's ticks in the air and on the ground (the jump's tick the last of them): the ones ahead are the same. */
	private int hopAir = HOP_TICKS - 1, hopGround = 1;
	/** The pitch this tick of the bounce was flown at. */
	private float flownPitch;
	/**
	 * Recast with No Durability: the chestplate is worn through each hop, the elytra going on only for the moment of
	 * each glide start (see {@link #bounce}).
	 */
	private boolean chestMode;
	/**
	 * chestplate on: a start has gone out since you last touched the ground; and ticks since it did. One a hop
	 * is enough (the glide hold covers the rest of it); a hop that runs long (off an edge) gets another every
	 * {@link #RESTART_TICKS}, as No Durability's swapping does, well inside the hold's second.
	 */
	private boolean hopStarted;
	private int sinceStart;
	private static final int RESTART_TICKS = 8;
	/**
	 * Ticks ahead a held stop is let go of before a chunk the anti-cheat doesn't count yet (see {@link #holdRoom}): before
	 * this tick's move takes you into one (it judges a move from where the one before left you).
	 */
	private static final int HOLD_ROOM_TICKS = 1;
	/** How far ahead {@link #holdRoom} looks, ticks. */
	private static final int HOLD_ROOM_MAX = 40;
	/**
	 * A late start is being sent this tick (see {@link Hop#lateStart}): the glide it begins lands at once, and is held
	 * through that landing (see {@link #onStartSent}).
	 */
	private boolean lateStarting;
	/**
	 * Ticks since the server's glide last (re)started, counted until the server says it stopped, landings
	 * included: it can miss one (the landing and the next hop's packets handled in the same server tick, with jitter or
	 * low TPS) and glide on through the next hop. The chestplate ends it at {@link #LONG_GLIDE}, room for jitter and lag
	 * short of the 20 that wear the elytra.
	 */
	private int longGlide;
	private static final int LONG_GLIDE = 10;
	/** A long glide is only cut this close to the ground, so dropping out of it can't cost a fall. */
	private static final double CUT_HEIGHT = 2.5;
	/** The lane's direction (where you faced, snapped; NaN until fixed) and a point on its line. */
	private float lane = Float.NaN;
	private Vec3 lineOrigin;
	/**
	 * Steering round something: off the line by {@code side} from {@code in} to {@code out} along the lane, eased out to
	 * it from {@code from} (where you were) starting at {@code start}, and back onto the line by {@code end}. As little
	 * and as briefly as goes round it. All the way clear to {@code top} over the floor: standing height, or the top of a
	 * jump going round a low ceiling.
	 */
	private record Round(double from, double side, double start, double in, double out, double end, double top, double margin, boolean hugsRail) {
		/**
		 * The same way with less room each side: what it was planned with keeps it from being given up over a tick's
		 * change of speed.
		 */
		Round kept() {
			return new Round(from, side, start, in, out, end, top, Math.max(0, margin - ROUND_PLAN_ROOM), hugsRail);
		}

		double offAt(double a) {
			if (a <= start) return from;
			if (a >= end) return 0;
			if (a < in) return from + (side - from) * ease((a - start) / (in - start));
			if (a <= out) return side;
			return side * ease((end - a) / (end - out));
		}

		/** How fast {@link #offAt} changes along the lane, per block. */
		double slopeAt(double a) {
			if (a <= start || a >= end || a > in && a <= out) return 0;
			if (a < in) return (side - from) * easeSlope((a - start) / (in - start)) / (in - start);
			return -side * easeSlope((end - a) / (end - out)) / (end - out);
		}

		private static double ease(double t) {
			t = Mth.clamp(t, 0, 1);
			return t * t * (3 - 2 * t);
		}

		private static double easeSlope(double t) {
			t = Mth.clamp(t, 0, 1);
			return 6 * t * (1 - t);
		}
	}

	private @Nullable Round round;
	/** Hops wait on the ground while you're faster than this (b/t), for a way round that only fits slower; NaN for none. */
	private double roundSpeedCap = Double.NaN;
	private BlockPos mining;
	private int portalWait;
	/** With Baritone: the job taking you past an obstacle (Elytra Fly's, shown in the Jobs window), while it runs. */
	private @Nullable Job<Void> handoff;
	/** With Baritone: your pitch when it took over (to look that way again after), and its settings before. */
	private float handoffPitch;
	/** Where you stood when Baritone took over. */
	private Vec3 handoffFrom = Vec3.ZERO;
	/** Baritone's settings changed for a handoff (it may break, place, use your blocks, never cross a portal), put back after. */
	private final Baritone.Overrides handoffSettings = Baritone.override();
	/** With Baritone: the spot it takes you to is at least this far ahead along the lane. */
	private static final double HANDOFF_MIN_AHEAD = 2;
	/** With Baritone: ticks without getting closer, and without Baritone going, that mean it can't get there. */
	private static final int PATH_STALL = 300, PATH_START = 40;
	/** With Baritone: setbacks without getting closer that mean it's walking into something it can't see. */
	private static final int PATH_SETBACKS = 10;
	/**
	 * Stuck where Baritone couldn't help and the lane looks clear: ticks before trying again, and how far away counts
	 * as having left.
	 */
	private static final int STUCK_RETRY = 1200;
	private static final double STUCK_LEFT = 3;
	/** How far along the lane you were each of the last {@link #STUCK_TICKS} ticks spent trying to move. */
	private final double[] progress = new double[STUCK_TICKS];
	private int progressCount;
	/** Game times of recent setbacks. */
	private final ArrayDeque<Long> setbacks = new ArrayDeque<>();
	/** Stuck, or set back too often: the lane counts as blocked until it's passed. */
	private boolean forcedBlock;
	private boolean warned;
	/** Ticks spent waiting for the chestplate before bouncing, and the most. */
	private int readyWait;
	private static final int READY_WAIT = 40;

	Recast(ElytraFly fly) {
		super(fly, ElytraFly.RECAST);
	}

	@Override
	protected void resetFlight() {
		roadEnds.clear();
		cancelHandoff();
		state = State.IDLE;
		groundY = Double.NaN;
		wantJump = wantForward = wantSneak = forcedBlock = warned = baritoneFailed = stuckHandoff = false;
		stuckAt = null;
		laneY = Double.NaN;
		letGo();
		putElytraBack();
		pauseTicks = progressCount = sinceStart = 0;
		hopAir = HOP_TICKS - 1;
		hopGround = 1;
		hopStarted = false;
		lane = Float.NaN;
		route = null;
		leg = 0;
		arrived = false;
		round = null;
		rise = null;
		lastPos = null;
		travelled = 0;
		setbacks.clear();
		stopMining();
	}

	@Override
	public String hudInfo() {
		return switch (state) {
			case BRAKING -> "Stopping";
			case WALKING, MINING -> "Mining";
			case FILLING -> "Filling";
			case UNDER -> "Low ceiling";
			case PATHING -> "Baritone";
			case WAITING -> "Loading";
			case BLOCKED -> "Blocked";
			case HUNGRY -> "Hungry";
			case BOUNCING -> pauseTicks > 0 ? "Flagged" : terrain() ? "Terrain" : String.format(Locale.ROOT, "%.0f°", lane);
			case IDLE -> null;
		};
	}

	// ---- what the mixins and other modules ask (through ElytraFlight) ---------------------------------------------

	/** The bounce lets the glide drop and opens it again itself: No Durability's catch keeps out of it. */
	@Override
	public boolean letsGlideDrop() {
		return bouncing();
	}

	boolean bouncing() {
		return state != State.IDLE;
	}

	/**
	 * Keep sprinting while gliding, so each jump off the ground adds the sprint boost without holding forward: when you
	 * could sprint at all (enough food, not blind), as Grim checks that. Clicks go through sprinting (core stops it for
	 * the server around them in the same tick); except in the air while a click waits for a still tick (where Grim also
	 * judges the keys you hold, see Inventory.clickWaiting): gliding, sprint changes nothing, so it's let go of with
	 * the keys and the click goes on the next tick, mid-hop.
	 */
	boolean holdsSprint() {
		var p = mc.player;
		return holdGlide && !yieldSprint && p != null && p.getFoodData().hasEnoughFood() && !p.hasEffect(MobEffects.BLINDNESS);
	}

	/** In the air with a click waiting, sprint is let go of (see {@link #holdsSprint}). */
	private boolean yieldSprint;

	/** Whether it has you on foot for now (walking round or clearing something, waiting): no gliding meanwhile. */
	boolean onFoot() {
		return switch (state) {
			case PATHING, WALKING, MINING, FILLING, UNDER, BLOCKED, WAITING, HUNGRY -> true;
			case IDLE, BOUNCING, BRAKING -> false;
		};
	}

	/**
	 * Whether the bounce may swap the elytra with a chestplate (Auto Armor leaves the chest slot alone meanwhile): with
	 * No Durability, all the while it's going, stops for obstacles included.
	 */
	@Override
	protected boolean swapsChest() {
		return chestSwaps() && bouncing();
	}

	// ---- tick -----------------------------------------------------------------------------------------------------

	@Override
	protected void input(InputEvent e) {
		if (wantJump) e.jump = true;
		if (wantForward) {
			e.forward = e.sprint = true;
			e.backward = e.left = e.right = false;
		}
		if (wantSneak) {
			// Up to a hole's edge: sneaking keeps you from walking off it.
			e.sneak = true;
			e.sprint = false;
		}
	}

	@Override
	protected void inputDone(InputEvent e) {
		// The bounce's jumps can't wait for a click (see holdsSprint): it gets its still tick in the air instead.
		if (e.jump && (wantJump || wantOpen) && state == State.BOUNCING) Myriad.inventory().keepKeys();
	}

	@Override
	protected void tickFlight() {
		wantJump = wantForward = wantSneak = yieldSprint = false;
		if (flagged) {
			flagged = false;
			pauseTicks = FLAG_PAUSE;
			countSetback();
		}
		// Bouncing through one is fine (it takes you only after a while in it); stopped in one, not. Only while it could fly
		// you on: with no elytra to glide with it stands by, and you walked into the portal yourself to go through it.
		if (state != State.BOUNCING && mc.player.onGround() && canGlide() && inNetherPortal(mc.player.getBoundingBox())) {
			leavePortal();
			return;
		}
		if (state == State.PATHING) {
			tickPathing();
			return;
		}
		if (!canGlide()) {
			stand();
			state = State.IDLE;
			if (lent != null) lentOver = true;
			return;
		}
		if (Float.isNaN(lane)) fixLine();
		if (arrived || lentOver) {
			stand();
			return;
		}
		// Too hungry to sprint: the bounce's push forward is the sprint jump's, so it would only hop on the spot (and take
		// that for stuck). It stops, says so, and goes on once you've eaten; eating, it bounces on meanwhile.
		if (tooHungry()) {
			if ((state == State.BOUNCING || state == State.BRAKING) && !brake()) {
				state = State.BRAKING;
				return;
			}
			stand();
			if (lent != null) {
				state = State.BLOCKED;
				lentOver = true;
				return;
			}
			if (state != State.HUNGRY) status("Too hungry to sprint: bouncing goes on once you've eaten (Auto Eat does it for you)", true);
			state = State.HUNGRY;
			return;
		}
		if (state == State.HUNGRY) state = State.IDLE;
		if (mc.player.onGround()) {
			groundY = mc.player.getY();
			if (Double.isNaN(laneY)) laneY = groundY;
		}
		Vec3 pos = mc.player.position();
		if (lastPos != null) travelled += Math.hypot(pos.x - lastPos.x, pos.z - lastPos.z);
		lastPos = pos;

		// A lent lane sets off without a bounce's worth of road clear: the module lending it checked what's ahead, and the
		// bounce ends at its first stop, so there's no stopping for the same thing over and over. Once under way, a stop
		// keeps what it's for in view as any does (braking, the look ahead shrinks with the speed).
		boolean settingOff = lent != null && !lentStarted;
		double range = state == State.BOUNCING || settingOff ? lookAhead() : Math.max(lookAhead(), terrain() ? TERRAIN_RESUME : RESUME_LOOK_AHEAD);
		// Steering round needs to see what's ahead in time to ease across to it (seen sooner, stops still start as late).
		if (state == State.BOUNCING && !terrain() && steerRound.get()) range = Math.max(range, ROUND_LOOK_AHEAD);
		Obstruction ahead;
		if (forcedBlock) ahead = new Obstruction(Hazard.STUCK, 0, List.of());
		// Well off the highway or below it (a setback, the way round something, a fall): back onto it first.
		else if (!terrain() && mc.player.onGround() && offLane()) ahead = new Obstruction(Hazard.OFF_LANE, 0, List.of());
		else ahead = terrain() ? scanTerrain(range) : scanAhead(range, Double.NaN, -0.2);
		if (state == State.BOUNCING && !terrain() && steerRound.get()) ahead = steerRound(ahead, range);
		else {
			round = null;
			roundSpeedCap = Double.NaN;
		}
		// A route's turn (or its end), or a lent lane's stop, is a stop like any other, nearer than what's past it.
		Obstruction turn = terrain() ? null : lent != null ? lentStop(range) : routeTurn(range);
		if (turn != null && (ahead == null || turn.distance() < ahead.distance())) ahead = turn;
		// Seen far off, it isn't dealt with yet: the bounce goes on while a stop begun later would still end short of it.
		// Whatever is past it is Baritone's to walk, the slow part, so the nearer it stops, the better.
		// Chunks that come while you're still stopping for them: called off from the ground, at what speed the landing left.
		boolean callOff = state == State.BRAKING && brakingForChunks && mc.player.onGround();
		if (ahead != null && (state == State.BOUNCING || callOff) && !terrain() && stopsShortOf(ahead)) ahead = null;
		if (stuckAt != null) {
			// A block only the server has (air on this side) looks clear from here, so bouncing on would only run into it,
			// hand over and fail again, for ever. Wait, trying again now and then, until it shows or you've left.
			if (ahead == null && ++stuckWait < STUCK_RETRY && mc.player.position().distanceTo(stuckAt) < STUCK_LEFT) {
				stand();
				state = State.BLOCKED;
				return;
			}
			stuckAt = null;
			baritoneFailed = false;
		}
		if (ahead != null) {
			handleObstacle(ahead);
			return;
		}
		// A stop once begun is finished before bouncing goes on: braking's dive isn't a hop, so where the hops would come
		// down isn't known again until you stand.
		if (state == State.BRAKING && !callOff && !brake()) return;
		if (state != State.BOUNCING && !readyToBounce()) return;
		if (state != State.BOUNCING) {
			brakingForChunks = false;
			stopMining();
			Myriad.placement().cancel(this);
			state = State.BOUNCING;
			warned = baritoneFailed = false;
			progressCount = 0;
			if (lent != null) lentStarted = true;
		}
		if (pauseTicks > 0) {
			// The server rejected a move: let its correction land before bouncing on from there. A glide the server
			// started before it still gets cut short meanwhile.
			pauseTicks--;
			spoofing = holdGlide = false;
			letGo();
			cutLongGlide(elytraOpen(), false);
			progressCount = 0;
			return;
		}
		if (trackStuck()) return;
		// Slowing for a way round that only fits slower (see slowForRound): as for a step, the glide let go on the ground, so
		// its friction takes the speed off in a tick or two (gliding, the ground doesn't slow you).
		boolean slowing = mc.player.onGround() && mc.player.getDeltaMovement().horizontalDistance() > roundSpeedCap;
		if (holdBackForStep() || slowing) {
			// No jump this tick: the glide let go, you slide a little slower and a little nearer (see holdBackForStep).
			spoofing = holdGlide = false;
			letGo();
			return;
		}
		bounce();
	}

	/**
	 * Before bouncing (on), or again after a stop: with No Durability, the chestplate is brought into the hotbar first,
	 * while you stand, since a click mid-bounce has to wait for a still moment it may not get. Only while one is on its
	 * way, and not for long.
	 */
	private boolean readyToBounce() {
		if (!chestSwaps() || !mc.player.onGround() || Myriad.elytra().chestSwap().ensurePair(true) != ChestSwap.Need.WAITING || ++readyWait > READY_WAIT) {
			readyWait = 0;
			return true;
		}
		stand();
		state = State.WAITING;
		return false;
	}

	/** One tick of the bounce itself. */
	private void bounce() {
		lateStarting = false;
		sampleRoad();
		Myriad.elytra().glideHold().arm(this);
		// Vanilla waits 10 ticks between held jumps; jump the tick you touch down.
		Interactions.setJumpCooldown(0);
		boolean ground = mc.player.onGround();
		if (ground && airTicks > 0) hopAir = airTicks;
		if (!ground && groundTicks > 0) hopGround = groundTicks;
		airTicks = ground ? 0 : airTicks + 1;
		groundTicks = ground ? groundTicks + 1 : 0;
		yieldSprint = !ground && Myriad.inventory().clickWaiting();
		sinceStart++;
		if (ground) {
			hopStarted = false;
			groundY = mc.player.getY();
			if (groundTicks == 1) paceTicks = timedPace(paceTicks());
		}
		Hop hop = hop(ground);
		flownPitch = hop.pitch();
		spoof(Float.isNaN(hop.yaw()) ? steeredYaw() : hop.yaw(), hop.pitch());
		if (ground) wantJump = hop.jump();

		boolean gliding = elytraOpen();
		if (gliding) holdGlide = true;
		// With No Durability the chestplate is worn through each hop: 2b2t wears the elytra by every tick
		// the server glides you, a stop doesn't reset its count (vanilla needs 20 ticks of one glide), so the server
		// should glide as little as it can. Each start puts the elytra on, starts the glide and puts the chestplate back
		// on in the same tick: the server glides for a tick at most, and the glide hold keeps you (and Grim) gliding
		// through the rest. No chestplate in the hotbar or off hand: one is brought in from the inventory.
		// Not while you eat (or use anything held): Grim stops it at every swap. Then the elytra stays on and the hops
		// glide as without No Durability, the server gliding them whole (a little wear, about a point a second of
		// eating): without glides the hops are a sprint jump slowed by eating, walking pace. It goes on before the first
		// bite (Auto Eat about to eat), so no bite is cut short; nothing is swapped again until you're done.
		boolean eating = chestSwaps() && (mc.player.isUsingItem() || AutoEat.wantsToEat());
		// A late start (see Hop) goes on the last tick in the air: the server glides from it to the landing, a tick at
		// most, with nothing swapped, so eating needn't stop it.
		boolean late = hop.lateStart();
		chestMode = !late && chestSwaps() && Myriad.elytra().chestSwap().ready() && !eating;
		// A late start opens the elytra worn, so it goes back on first when the hops before had the chestplate on.
		if ((eating || late && chestSwaps()) && !mc.player.isUsingItem() && !Myriad.elytra().chestSwap().elytraWorn()) Myriad.elytra().chestSwap().restoreElytra();
		boolean mayGlide = late || !eating || Myriad.elytra().chestSwap().elytraWorn();
		if (chestSwaps() && !late) noDur.chestplateAtHand(false);
		boolean cleared = Myriad.elytra().glideHold().cleared(this);
		// What's worn only counts once the server has answered the last swap (see Myriad.elytra().chestSwap().settled):
		// with jitter the client can show a moment that's already past, and swapping on that puts the client and Grim
		// out of step.
		boolean settled = !chestMode || Myriad.elytra().chestSwap().settled();
		boolean startDue = late ? landsThisTick(hop.pitch()) : !chestMode || !hopStarted || sinceStart >= RESTART_TICKS;
		// Grim already knows the server stopped the glide (its ping got answered before the hold could take it, see
		// Myriad.elytra().glideHold().exposed): start again at once, or it sets you back for gliding on. Without
		// waiting for the last swap to settle: the stop is the server's answer to it.
		boolean exposed = Myriad.elytra().glideHold().exposed(this);
		// Where nothing holds the stop back from the anti-cheat (6b6t), only once the server has answered the last start:
		// a stop older than it would have this start end the glide that one began. A late start waits for it everywhere:
		// the server's glide of a tick says it glides and then that it stopped a tick apart, and a start between the two
		// would be a second start to Grim.
		boolean answered = !late && AntiCheat.inEffect().simulatesGlide() || Myriad.elytra().glideHold().stoppedSinceStart(this);
		// While the stop is held, the anti-cheat counts no chunk that comes meanwhile (see GlideHold.chunkKnown), and
		// sets you back standing in one. A hold about to carry you into one ends first: in the air with a start, as if
		// exposed, where one may go now; otherwise it's let go and the glide with it, and you land, or fall the rest of
		// the hop, as the server has it, taking off again as usual from there. Not on a tick whose start lets it go anyway.
		boolean startsNow = cleared && answered && !ground && airTicks >= 2 && !jumpedLastTick && (exposed || settled && startDue);
		if (!startsNow && holdRoom() < HOLD_ROOM_TICKS) {
			if (!ground && !late && cleared && answered && airTicks >= 2 && !jumpedLastTick) {
				exposed = true;
			} else {
				Myriad.elytra().glideHold().release(this);
				holdGlide = false;
				mc.player.stopFallFlying();
				return;
			}
		}
		if (late && exposed && !ground) {
			// Grim already has the glide stopped, and a start this far through a hop is set back (2b2t, live): the rest of
			// the hop goes as the fall it expects, and the next landing starts again as usual.
			Myriad.elytra().glideHold().release(this);
			holdGlide = false;
			mc.player.stopFallFlying();
		} else if (cleared && answered && !ground && airTicks >= 2 && (exposed || settled && startDue)) {
			// The server stopped the glide (at the landing, or when the chestplate went on) and the client kept it up:
			// start it again now you're back in the air, the held ping answers first (on the tick jump goes down) so
			// Grim sees the stop, then the start.
			if (!jumpedLastTick) {
				Myriad.elytra().glideHold().release(this);
				if (chestMode && Myriad.elytra().chestSwap().startGlide()) {
					// The start (the elytra on first, if it's off) is sent here; the chestplate goes straight back on.
					Myriad.elytra().chestSwap().swap();
					hopStarted = true;
					sinceStart = 0;
				} else {
					// Not gliding for vanilla's check this tick, so its jump press opens the elytra (and sends the start).
					holdGlide = false;
					mc.player.stopFallFlying();
				}
			}
			if (mayGlide) {
				startGliding();
				lateStarting = late;
			}
		} else if (!gliding && !ground && !cleared && mayGlide && (!late || landsThisTick(hop.pitch()))) {
			// Take off the same way, after the first jump or off a ledge. With the chestplate on through each hop, as a
			// restart: the elytra on, the start and the chestplate back on in one tick, the client (and Grim) gliding on
			// with the hold. Left to vanilla (the elytra put on, its jump press starting the glide), the server would
			// glide you to the landing: the first hop, and the first after you eat, a Baritone hand-over or a setback.
			if (chestMode && airTicks >= 2 && settled && !jumpedLastTick && Myriad.elytra().chestSwap().startGlide()) {
				Myriad.elytra().chestSwap().swap();
				// The client glides from this start too, as vanilla's would have it (or the next tick takes off again:
				// a second start while Grim has you gliding, its ElytraA).
				mc.player.startFallFlying();
				holdGlide = true;
				hopStarted = true;
				sinceStart = 0;
			}
			startGliding();
			lateStarting = late;
		} else {
			cutLongGlide(gliding, cleared);
		}
	}

	/**
	 * A late start went out (on the last tick in the air): the server glides from it to the landing, a tick at most, and
	 * its stop comes after. Until then the glide is held, so touching down doesn't end it on the client: the hold then
	 * keeps it up through the next hop, as for any landing.
	 */
	@Subscribe(packets = ServerboundPlayerCommandPacket.class)
	private void onStartSent(PacketEvent.Send e) {
		if (lateStarting && ((ServerboundPlayerCommandPacket) e.packet()).getAction() == ServerboundPlayerCommandPacket.Action.START_FALL_FLYING) {
			holdGlide = true;
			lateStarting = false;
		}
	}

	/** This tick of the bounce: Recast's own, unless a {@link #HOP} hook flies it differently. */
	private Hop hop(boolean ground) {
		float pitch = mc.player.getDeltaMovement().y > DIVE_UNTIL_Y && !climbing() ? 90 : 4;
		Hop asked = new Hop(ground, groundTicks, airTicks, groundY, laneDir(), terrain(), pitch, !ground || groundTicks > paceTicks, false, cornerSafe(steeredYaw(), ground));
		if (!HOP.hooked()) return asked;
		Hop hooked = HOP.call(this, asked, h -> h);
		return hooked != null ? hooked : asked;
	}

	/** Whether this tick's move lands, by the glide's own maths at {@code pitch}. */
	private boolean landsThisTick(float pitch) {
		var p = mc.player;
		double cos = Math.cos(Math.toRadians(pitch)), lift = cos * cos;
		double vy = p.getDeltaMovement().y + p.getGravity() * (-1 + lift * 0.75);
		if (vy < 0) vy += vy * -0.1 * lift;
		return p.getY() + vy * 0.98 <= groundY + 1e-4;
	}

	/**
	 * Counts the server's glide since it started (see {@link #longGlide}) and, with No Durability, ends it with the
	 * chestplate once it runs long: only once the server has answered the last swap, and with the ground close below.
	 */
	private void cutLongGlide(boolean gliding, boolean cleared) {
		var p = mc.player;
		longGlide = cleared || !gliding || !Myriad.elytra().chestSwap().elytraWorn() ? 0 : longGlide + 1;
		if (!chestMode || longGlide < LONG_GLIDE || !Myriad.elytra().chestSwap().settled()) return;
		if (mc.level.noBlockCollision(p, p.getBoundingBox().expandTowards(0, -CUT_HEIGHT, 0))) return;
		Myriad.elytra().chestSwap().swap();
		longGlide = 0;
	}

	/**
	 * Something's in the way (or the lane ahead hasn't loaded): stop the bounce first, then deal with it once you're
	 * standing.
	 */
	private void handleObstacle(Obstruction ahead) {
		if (state == State.BOUNCING || state == State.BRAKING) {
			if (!brake()) {
				state = State.BRAKING;
				brakingForChunks = ahead.hazard() == Hazard.UNLOADED;
				return;
			}
		}
		if (lent != null && ahead.hazard() != Hazard.UNLOADED) {
			// A lent lane: standing, at its stop or short of anything else, it's the other module's again. Chunks that
			// haven't come are waited for, as ever.
			stand();
			state = State.BLOCKED;
			lentOver = true;
			return;
		}
		if (terrain()) {
			// On terrain it only stops: you look another way, and it bounces on once that's clear.
			stand();
			forcedBlock = false;
			state = ahead.hazard() == Hazard.UNLOADED ? State.WAITING : State.BLOCKED;
			if (state == State.BLOCKED && !warned) {
				status((ahead.hazard() == Hazard.HOLE ? "A drop or water ahead" : "Something in the way") + ": stopped, look another way to go on", true);
			}
			warned = state == State.BLOCKED;
			return;
		}
		boolean clear = obstacles.get() == Obstacles.CLEAR;
		// Baritone takes you past when it's installed; mining and filling here only without it.
		boolean baritone = clear && Baritone.isAvailable();
		if (ahead.hazard() != Hazard.HOLE) Myriad.placement().cancel(this);
		switch (ahead.hazard()) {
			case UNLOADED -> {
				// Not an obstacle: wait where you are until it loads, then bounce on.
				stand();
				state = State.WAITING;
			}
			case CEILING -> walkUnder();
			case BLOCKS -> {
				if (!clear) blocked("Lane blocked");
				else if (baritone) handOff(ahead.distance(), "Lane blocked");
				else {
					// Unbreakable blocks (bedrock, barriers) can only be walked round.
					BlockPos breakable = null;
					for (BlockPos pos : ahead.blocks()) {
						if (mc.level.getBlockState(pos).getDestroySpeed(mc.level, pos) >= 0) {
							breakable = pos;
							break;
						}
					}
					if (breakable != null) mineOrApproach(breakable);
					else blocked("Lane blocked by something unbreakable");
				}
			}
			case HOLE -> {
				if (!clear) blocked("Hole in the lane");
				else if (baritone) handOff(ahead.distance(), "Hole in the lane");
				else if (!fillHole(ahead)) blocked("Hole in the lane, and no blocks to fill it");
			}
			case STUCK -> {
				forcedBlock = false;
				if (baritone) {
					stuckHandoff = true;
					handOff(1, "Stuck (or set back over and over)");
				} else blocked("Stuck (or set back over and over)");
			}
			case OFF_LANE -> {
				if (baritone) handOff(0, "Off the highway");
				else blocked("Off the highway");
			}
			case TURN -> {
				// A stop at speed ends up to a hop short: the rest on foot, then the turn.
				if (ahead.distance() - STAND_OFF > TURN_REACH) walkToTurn();
				else nextLeg();
			}
		}
	}

	/**
	 * Stops bouncing the way a player would, so nothing about it looks odd to the server: no more jumps and the glide let
	 * go, diving (along the lane) to land soon, then sliding to a halt. True once you're standing still.
	 */
	private boolean brake() {
		holdGlide = false;
		letGo();
		putElytraBack();
		var p = mc.player;
		// Still flying while the elytra's open, the tick you land too: along the lane, not where the camera looks.
		if (!p.onGround() || elytraOpen()) {
			spoof(heading(), 90);
			return false;
		}
		spoofing = false;
		Vec3 v = p.getDeltaMovement();
		return v.x * v.x + v.z * v.z < 0.03 * 0.03;
	}

	/**
	 * Whether a stop begun next tick would still end {@link #STAND_OFF} short of {@code ahead}: it brakes by diving to
	 * land, so it comes down at this hop's landing at the latest (on the ground, at the end of the hop it jumps into
	 * now), then slides a little. Things that aren't in the lane (stuck, off it) are dealt with at once.
	 */
	private boolean stopsShortOf(Obstruction ahead) {
		if (ahead.hazard() != Hazard.BLOCKS && ahead.hazard() != Hazard.HOLE && ahead.hazard() != Hazard.CEILING
			&& ahead.hazard() != Hazard.UNLOADED && ahead.hazard() != Hazard.TURN && ahead.hazard() != Hazard.END) return false;
		List<Touchdown> downs = touchdowns(ahead.distance());
		var p = mc.player;
		int next = p.onGround() ? 1 : 0;
		if (downs.size() <= next) return false;
		Vec3 v = p.getDeltaMovement();
		double speed = Math.hypot(v.x, v.z);
		boolean chunks = ahead.hazard() == Hazard.UNLOADED;
		// A hop can come down further on than the glide's maths has it, and over a drop that's too late to find out.
		double slide = speed * (chunks ? CHUNK_SLIDE_TICKS : SLIDE_TICKS + (ahead.hazard() == Hazard.HOLE ? STOP_MARGIN_TICKS : 0));
		// Each tick on the ground can still choose to stop, so only the hop itself commits you, not the wait before it.
		double stop = downs.get(next).land() - (chunks && next == 1 ? downs.get(0).takeoff() : 0) + slide;
		double limit = ahead.distance() - (chunks ? CHUNK_STOP_OFF : STAND_OFF);
		// Hops clear a short gap, but a stop can't end on one: where it would have to, it ends before it instead.
		if (timedHops()) {
			double gap = gapBetween(limit - stop, limit);
			if (!Double.isNaN(gap)) limit = gap - STAND_OFF;
		}
		return stop < limit;
	}

	/** Whether a stop begun now still ends short of {@code ahead}. */
	private boolean canStop(Obstruction ahead) {
		List<Touchdown> downs = touchdowns(ahead.distance());
		if (downs.isEmpty()) return false;
		return downs.get(0).land() + mc.player.getDeltaMovement().horizontalDistance() * SLIDE_TICKS < ahead.distance();
	}

	/** Food at 6 or less (Minecraft's line for sprinting), and nothing eating or about to. */
	private boolean tooHungry() {
		var p = mc.player;
		return p.getFoodData().getFoodLevel() <= 6 && !p.getAbilities().mayfly && !p.isUsingItem() && !AutoEat.wantsToEat();
	}

	/** Stops Baritone if it's been handed the way: its cancel puts Baritone's settings back as it ends. */
	private void cancelHandoff() {
		Job<Void> h = handoff;
		handoff = null;
		if (h != null) h.cancel();
	}

	/** Standing in front of an obstacle: no flight, nothing pressed. */
	private void stand() {
		spoofing = holdGlide = false;
		letGo();
		putElytraBack();
	}

	private void blocked(String why) {
		stand();
		state = State.BLOCKED;
		if (ifBlocked.get() == IfBlocked.DISCONNECT) {
			leave(why);
			return;
		}
		if (!warned) status(why + ", waiting until it's clear", true);
		warned = true;
	}

	/**
	 * What Recast is doing about the lane (Baritone taking you past something, waiting at a block): one notification,
	 * each replacing the last (the same one again is counted on it), not a stack of them on a broken stretch.
	 */
	private void status(String message, boolean warning) {
		Myriad.notifications().toast(name(), message)
			.level(warning ? Notifications.Level.WARNING : Notifications.Level.INFO)
			.lasting(warning ? 4000 : 3000)
			.replacing("essentials:recast")
			.show();
	}

	/**
	 * Fills a hole in the lane, placing blocks only at floor level: walks up to its edge (sneaking, so you don't walk
	 * off it), then places the gaps under where you'd walk, nearest first, each against one already there. False when
	 * there are no blocks to place.
	 */
	private boolean fillHole(Obstruction hole) {
		int slot = fillerSlot();
		if (slot == -1) return false;
		stopMining();
		state = State.FILLING;
		progressCount = 0;
		if (slot < 0) {
			// Being brought into the hotbar.
			stand();
			return true;
		}
		// As if sneaking against a chest or other block that would open instead.
		Placement.Options options = Placement.Options.STRICT.withRotate(true).withSneak(true);
		Vec3 eye = mc.player.getEyePosition();
		for (BlockPos gap : holeGaps(hole.distance())) {
			if (Myriad.placement().isPending(gap)) {
				stand();
				return true;
			}
			if (eye.distanceTo(Vec3.atCenterOf(gap)) > PLACE_REACH) break;
			if (Myriad.placement().check(gap, options).ok()) {
				stand();
				// Standing still first: the placement aims, then clicks a tick later from where you were when it aimed.
				if (mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4) Myriad.placement().place(this, gap, slot, options);
				return true;
			}
		}
		// Nothing to place from here: closer, along the lane, sneaking up to the edge.
		spoof(steeredYaw(), 0);
		wantForward = wantSneak = true;
		return true;
	}

	/** The floor blocks missing under where you'd walk along the lane, from just before the hole on, nearest first. */
	private List<BlockPos> holeGaps(double distance) {
		Vec3 dir = laneDir();
		AABB box = mc.player.getBoundingBox();
		int floorBlock = Mth.floor(floorY()) - 1;
		AABB feet = new AABB(box.minX, floorBlock + 0.1, box.minZ, box.maxX, floorBlock + 0.9, box.maxZ);
		List<BlockPos> gaps = new ArrayList<>();
		for (double d = Math.max(0, distance - 1); d <= distance + HOLE_SPAN; d += SWEEP_STEP / 2) {
			AABB at = feet.move(dir.scale(d));
			for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(at.minX, at.minY, at.minZ), BlockPos.containing(at.maxX, at.maxY, at.maxZ))) {
				if (!gaps.contains(pos) && mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty()) gaps.add(pos.immutable());
			}
		}
		return gaps;
	}

	/** Ordinary building blocks, the kind holes are filled with. */
	private static boolean isFiller(ItemStack s) {
		return s.getItem() instanceof BlockItem && Target.solid().preference(s) >= 0;
	}

	/** A hotbar slot with ordinary building blocks: -1 if there are none at all, -2 while some are brought in. */
	private int fillerSlot() {
		var inv = Myriad.inventory();
		Predicate<ItemStack> filler = Recast::isFiller;
		int slot = inv.findInHotbar(filler);
		if (slot >= 0) return slot;
		int from = inv.findInInventory(filler);
		if (from < 0) return -1;
		inv.pullToHotbar(from, s -> false);
		return -2;
	}

	/**
	 * Under a ceiling too low to hop (a two-high tunnel, a roof over the lane), or on the way to one: walks along the
	 * lane, sprinting, without mining anything, until there's room overhead to bounce on from.
	 */
	private void walkUnder() {
		if (state == State.MINING) stopMining();
		state = State.UNDER;
		spoof(steeredYaw(), 0);
		wantForward = true;
		trackStuck();
	}

	/**
	 * Standing in a nether portal, however you got there: out of it before it takes you to another dimension (it takes
	 * four seconds), the shortest way along the lane or across it to where you stand clear of it. Baritone, if it's
	 * taking you somewhere, is stopped first; once you're out, what's ahead is dealt with as usual.
	 */
	private void leavePortal() {
		cancelHandoff();
		stopMining();
		stand();
		AABB box = mc.player.getBoundingBox();
		float way = lane;
		double nearest = Double.MAX_VALUE;
		for (int i = 0; i < 4; i++) {
			Vec3 dir = Vec3.directionFromRotation(0, lane + 90 * i);
			for (double d = SWEEP_STEP / 2; d < nearest && d <= PORTAL_EXIT; d += SWEEP_STEP / 2) {
				AABB at = box.move(dir.scale(d));
				if (!mc.level.noCollision(mc.player, at)) break;
				if (inNetherPortal(at)) continue;
				nearest = d;
				way = lane + 90 * i;
			}
		}
		state = State.WALKING;
		spoof(way, 0);
		wantForward = true;
	}

	private boolean inNetherPortal(AABB box) {
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
			if (mc.level.getBlockState(pos).is(Blocks.NETHER_PORTAL)) return true;
		}
		return false;
	}

	/** Mines the block once it's in reach, walking along the lane up to it first. */
	private void mineOrApproach(BlockPos pos) {
		if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) <= MINE_REACH) {
			stand();
			if (!pos.equals(mining)) stopMining();
			// Asked every tick (asking again for the same block is free), so a refused or dropped break is tried again.
			mine(pos);
			state = State.MINING;
			progressCount = 0;
			return;
		}
		if (state == State.MINING) stopMining();
		state = State.WALKING;
		// Walk the lane's way whatever the camera does (the spoofed yaw moves you), back towards its line.
		spoof(steeredYaw(), 0);
		wantForward = true;
		trackStuck();
	}

	/**
	 * Counts the server's setbacks: a few in a short while (something the bounce keeps running into that isn't a
	 * block, or a check it keeps failing) count as the lane being blocked.
	 */
	private void countSetback() {
		long now = mc.level.getGameTime();
		if (state == State.PATHING) pathSetbacks++;
		setbacks.addLast(now);
		while (!setbacks.isEmpty() && now - setbacks.peekFirst() > SETBACK_WINDOW) setbacks.removeFirst();
		if (setbacks.size() >= SETBACK_LIMIT && state == State.BOUNCING) {
			setbacks.clear();
			forcedBlock = true;
		}
	}

	/** Whether you've been trying to move along the lane without getting anywhere; if so the lane counts as blocked. */
	private boolean trackStuck() {
		// Eating slows you nearly to a stop (and starts no glides, see bounce): that's not being stuck.
		if (mc.player.isUsingItem()) {
			progressCount = 0;
			return false;
		}
		double along = terrain() ? travelled : along(mc.player.position());
		int slot = progressCount % STUCK_TICKS;
		boolean stuck = progressCount >= STUCK_TICKS && along - progress[slot] < STUCK_PROGRESS;
		progress[slot] = along;
		progressCount++;
		if (!stuck) return false;
		progressCount = 0;
		forcedBlock = true;
		return true;
	}

	/**
	 * Lets go of a held glide stop: Grim gets its answers and takes the glide as stopped, as the server already does, so
	 * the client stops gliding there too.
	 */
	private void letGo() {
		boolean cleared = Myriad.elytra().glideHold().cleared(this);
		Myriad.elytra().glideHold().disarm(this);
		if (cleared && mc.player != null && elytraOpen()) mc.player.stopFallFlying();
	}

	/** After bouncing with the chestplate on, the elytra goes back on. */
	private void putElytraBack() {
		if (chestMode && mc.player != null) Myriad.elytra().chestSwap().restoreElytra();
		chestMode = false;
	}

	// ---- Baritone -------------------------------------------------------------------------------------------------

	/**
	 * Hands over to Baritone: a goal on the lane's line past {@code distance} ahead (back onto the lane where you are,
	 * for 0), with a floor and room to bounce from, reached however Baritone can, mining and placing. Once it's there you
	 * face along the lane again and bouncing goes on. If it can't get there, the lane counts as blocked ({@code why}),
	 * until bouncing goes on again.
	 */
	private void handOff(double distance, String why) {
		stand();
		if (baritoneFailed) {
			blocked(why + " and Baritone can't get past");
			return;
		}
		// A little ahead at least: standing off the line beside what's in the way, with the line itself clear, the spot
		// past it would be where you stand, and Baritone would be done before it moved you back onto the line.
		Vec3 target = clearSpotPast(along(mc.player.position()) + Math.max(distance, HANDOFF_MIN_AHEAD));
		if (target == null) {
			baritoneFailed = true;
			if (stuckHandoff) holdStuck();
			blocked(why + " and there's nowhere to bounce from past it");
			return;
		}
		handoffPitch = mc.player.getXRot();
		handoffFrom = mc.player.position();
		handoffSettings.close();
		handoffSettings.set("allowBreak", true).set("allowPlace", true);
		// Never through a nether portal: it walks through them otherwise, and stopping in one takes you to another dimension.
		if (Baritone.getSetting("blocksToAvoid") instanceof List<?> avoid && !avoid.contains(Blocks.NETHER_PORTAL)) {
			List<Object> blocks = new ArrayList<>(avoid);
			blocks.add(Blocks.NETHER_PORTAL);
			handoffSettings.set("blocksToAvoid", blocks);
		}
		// It builds only with its throwaway blocks (dirt, cobblestone...): yours count too meanwhile (obsidian, say),
		// from the hotbar (one is brought in if they're all in the inventory).
		if (Baritone.getSetting("acceptableThrowawayItems") instanceof List<?> throwaway) {
			List<Object> items = new ArrayList<>(throwaway);
			var inv = mc.player.getInventory();
			for (int i = 0; i < 36; i++) {
				ItemStack stack = inv.getItem(i);
				if (isFiller(stack) && !items.contains(stack.getItem())) items.add(stack.getItem());
			}
			if (items.size() > throwaway.size()) {
				handoffSettings.set("acceptableThrowawayItems", items);
				fillerSlot();
			}
		}
		// Recast says itself what a failure means for the lane (onFailed keeps core's own notice of it away).
		handoff = Myriad.jobs().start(fly, Step.of("Past it", () -> new PastIt(target, why)).named(why + ": Baritone")
			.onFailed(w -> baritoneFailed = true).finallyDo(this::endHandoff));
		status(why + ": Baritone is taking you past it", false);
		state = State.PATHING;
	}

	/** Baritone's settings back as they were. */
	private void endHandoff() {
		handoffSettings.close();
	}

	private void holdStuck() {
		stuckHandoff = false;
		stuckAt = mc.player.position();
		stuckWait = 0;
	}

	/** Standing well to the side of the lane's line, or below its height. */
	private boolean offLane() {
		Vec3 pos = mc.player.position();
		return Math.abs(offLine(pos)) > RECENTRE_DISTANCE || !Double.isNaN(laneY) && pos.y < laneY - LANE_DROP;
	}

	/**
	 * While the hand-off job runs, you're Baritone's. Once it's done you face along the lane (Baritone turned you while it
	 * walked) and bounce on; if it failed, the lane counts as blocked. Cancelled (from the Jobs window, say), you wait
	 * at the block as if it were blocked, but If Blocked's disconnect is left out: the player stopped it.
	 */
	private void tickPathing() {
		spoofing = false;
		holdGlide = false;
		letGo();
		Job<Void> h = handoff;
		if (h == null || h.state().isActive()) return;
		handoff = null;
		// Done without moving you: it can't take you anywhere this obstacle isn't, so handing over again would only repeat.
		boolean nowhere = h.state() == Job.State.DONE && mc.player.position().distanceTo(handoffFrom) < 1;
		if (nowhere) baritoneFailed = true;
		if (stuckHandoff && (nowhere || h.state() == Job.State.FAILED)) {
			baritoneFailed = true;
			holdStuck();
			blocked("Stuck on something the game isn't showing (a block only the server has?), and Baritone can't get past");
			return;
		}
		stuckHandoff = false;
		if (h.state() == Job.State.DONE) {
			// As the lane was fixed: along it, the camera's own way round so it doesn't spin.
			mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(lane - mc.player.getYRot()));
			mc.player.setXRot(handoffPitch);
			state = State.BOUNCING;
			progressCount = 0;
			return;
		}
		baritoneFailed = true;
		Why why = h.why();
		if (h.state() == Job.State.FAILED && why != null && why.is(Why.BLOCKED)) {
			blocked(why.detail());
			return;
		}
		stand();
		state = State.BLOCKED;
		if (!warned) status("Baritone was stopped, waiting until it's clear", true);
		warned = true;
	}

	/**
	 * Baritone walking you to a spot past an obstacle, mining and placing as it must: done once you stand on the lane's
	 * line at the spot (or past it); failed as blocked if Baritone won't take the goal, stops short, or gets no closer
	 * for {@link #PATH_STALL} ticks. One goal per obstacle: it never tries another.
	 */
	private final class PastIt implements Step.Run<Void> {
		private final Vec3 target;
		private final String why;
		/** The closest it has got, ticks since it got closer, and ticks since Baritone last said it was going. */
		private double best = Double.MAX_VALUE;
		private int stall, idle;
		private boolean refused;

		PastIt(Vec3 target, String why) {
			this.target = target;
			this.why = why;
		}

		@Override
		public void start(JobContext ctx) {
			pathSetbacks = 0;
			refused = !Baritone.pathTo(Mth.floor(target.x), Mth.floor(target.y + 0.1), Mth.floor(target.z));
		}

		@Override
		public Progress<Void> tick(JobContext ctx) {
			if (refused) return Progress.failed(Why.of(Why.BLOCKED, why + " and Baritone can't get past"));
			Vec3 pos = mc.player.position();
			// At the goal's height too: left on top of what was in the way (Baritone climbed it), the goal can be just
			// ahead and below, and bouncing from up there runs straight back into it.
			if (mc.player.onGround() && along(pos) >= along(target) - 1 && Math.abs(offLine(pos)) <= 1 && Math.abs(pos.y - target.y) < 0.6
				&& !offLane()) {
				Baritone.stop();
				return Progress.done();
			}
			double left = pos.distanceTo(target);
			if (left < best - 0.5) {
				best = left;
				stall = 0;
				pathSetbacks = 0;
			}
			// Give the pathfinder a moment to start (or to work out the next stretch) before taking it as having stopped.
			idle = Baritone.isPathing() ? 0 : idle + 1;
			if (++stall < PATH_STALL && idle < PATH_START && pathSetbacks < PATH_SETBACKS) return Progress.running();
			Baritone.stop();
			return Progress.failed(Why.of(Why.BLOCKED, "Baritone couldn't get past"));
		}

		@Override
		public void pause(JobContext ctx) {
			Baritone.pause(ctx.job());
		}

		@Override
		public void resume(JobContext ctx) {
			Baritone.resume(ctx.job());
		}

		@Override
		public void cancel(JobContext ctx) {
			Baritone.resume(ctx.job());
			Baritone.stop();
		}

		@Override
		public String status() {
			return String.format(Locale.ROOT, "%.0f blocks to go", mc.player.position().distanceTo(target));
		}
	}

	/**
	 * The first spot from {@code from} along the line (and the one after it) you could stand and bounce from: with room
	 * overhead to hop if there's one within reach, otherwise anywhere you can stand (it walks on from there under the
	 * ceiling).
	 */
	private Vec3 clearSpotPast(double from) {
		// Where bouncing can start again: clear for as far as a start from standing looks (it would only stop again
		// otherwise, a few blocks on, for the next thing in the way). Failing that, anywhere to stand past it.
		for (int run : new int[]{(int) START_SPAN, 1}) {
			for (double height : new double[]{JUMP_TOP, STAND_HEIGHT}) {
				for (double t = Math.ceil(from); t < from + PASS_SEARCH; t++) {
					if (clearRun(t, run, height)) return pointOnLine(t);
				}
			}
		}
		return null;
	}

	/** Whether there's room to stand on the line from {@code t} along it to {@code run} blocks further. */
	private boolean clearRun(double t, int run, double height) {
		for (int k = 0; k <= run; k++) {
			if (!standable(pointOnLine(t + k), height)) return false;
		}
		return true;
	}

	private boolean standable(Vec3 feet, double height) {
		AABB body = new AABB(feet.x - 0.3, feet.y + FLOOR_CLEARANCE, feet.z - 0.3, feet.x + 0.3, feet.y + height, feet.z + 0.3);
		if (!loaded(feet) || blocksIn(body, null) || inNetherPortal(body)) return false;
		BlockPos floor = BlockPos.containing(feet.x, feet.y - 0.5, feet.z);
		return !mc.level.getBlockState(floor).getCollisionShape(mc.level, floor).isEmpty();
	}

	// ---- the lane --------------------------------------------------------------------------------------------------

	/** The way the lane runs: on terrain, where you look. */
	private Vec3 laneDir() {
		return Vec3.directionFromRotation(0, heading());
	}

	private float heading() {
		return terrain() ? mc.player.getYRot() : lane;
	}

	/** Whether it follows the ground where you look (Ground: Terrain); never on a lent lane. */
	private boolean terrain() {
		return lent == null && ground.get() == Ground.TERRAIN;
	}

	/** Lends this flight a lane (see {@link Lent}), or takes it back (null); set before Elytra Fly turns on. */
	void lend(@Nullable Lent lane) {
		lent = lane;
		lentStarted = lentOver = false;
	}

	@Nullable Lent lent() {
		return lent;
	}

	/** Whether the lent lane's bounce is over: standing, at its stop or short of something else. */
	boolean lentOver() {
		return lentOver;
	}

	/** The lent lane's stop ahead within {@code range}, as something to stop short of; null when it's further off. */
	private @Nullable Obstruction lentStop(double range) {
		double left = lent.stopAt().getAsDouble() - along(mc.player.position());
		return left > range ? null : new Obstruction(Hazard.END, Math.max(0, left), List.of());
	}

	/**
	 * Fixes the lane: where you face, rounded as Snap says (the nearest highway direction by default), through the middle
	 * of the block you're on (on a highway, diagonal or not, that's a line through the middle of its blocks). With
	 * Highway Snap, beside or on one of 2b2t's highways that runs the way you face, down the middle of that one instead.
	 * A lent lane is taken as it's given.
	 */
	private void fixLine() {
		var p = mc.player;
		if (lent != null) {
			lane = Mth.wrapDegrees(lent.yaw());
			lineOrigin = new Vec3(lent.origin().x, p.getY(), lent.origin().z);
			return;
		}
		lane = Mth.wrapDegrees(fly.snap(p.getYRot()));
		lineOrigin = new Vec3(p.getBlockX() + 0.5, p.getY(), p.getBlockZ() + 0.5);
		if (highwaySnap.get() && !terrain() && Highways.here()) snapToHighway(p.getX(), p.getY(), p.getZ(), p.getYRot());
		if (routing() && !terrain()) planRoute();
		if (line.get() == Line.BETWEEN_BLOCKS) lineOrigin = lineOrigin.add(betweenBlocks(offLine(p.position()) >= 0 ? 1 : -1));
	}

	/**
	 * Route To: the route over 2b2t's highways from where you are to where the network comes nearest the waypoint (see
	 * {@link Highways#route}), round stretches reported blocked with Blocked Reports; its first leg becomes the lane.
	 * Without the waypoint, off the network, or with no way there, the lane you face, and a word why.
	 */
	private void planRoute() {
		route = null;
		leg = 0;
		arrived = false;
		if (!Highways.here()) {
			status("Route To: not on 2b2t's Nether highways, flying the lane you face", true);
			return;
		}
		String name = routeTo.get().trim();
		Waypoint waypoint = Myriad.maps().waypoint(name).orElse(null);
		Vec3 to = waypoint == null ? null : Myriad.maps().positionHere(waypoint);
		if (to == null) {
			status("Route To: no waypoint called " + name + ", flying the lane you face", true);
			return;
		}
		if (blockedReports.get()) Highways.Reports.refresh();
		var p = mc.player;
		List<Highways.Leg> legs = Highways.route(p.getX(), p.getZ(), to.x, to.z, HIGHWAY_SNAP_RANGE,
			blockedReports.get() ? Highways.Reports.avoid() : Highways.Avoid.NOTHING);
		if (legs == null) {
			status("Route To: no highway beside you to start from, flying the lane you face", true);
			return;
		}
		route = legs;
		if (legs.isEmpty()) {
			arrive();
			return;
		}
		startLeg();
	}

	/**
	 * The current leg as the lane: its way, down the middle of its highway's floor where it starts (see {@link #floorMiddle}).
	 * What was worked out along the last lane (where its road ended, a way round, the hops' timing, progress and setbacks
	 * on it) starts afresh, as when Recast is turned on.
	 */
	private void startLeg() {
		Highways.Leg l = route.get(leg);
		var p = mc.player;
		if (leg > 0) {
			roadEnds.clear();
			round = null;
			rise = null;
			hopAir = HOP_TICKS - 1;
			hopGround = 1;
			hopStarted = false;
			sinceStart = pauseTicks = progressCount = 0;
			stuckAt = null;
			forcedBlock = warned = baritoneFailed = stuckHandoff = false;
			setbacks.clear();
		}
		lane = Mth.wrapDegrees(l.yaw());
		Highways.Near at = new Highways.Near(l.stretch(), l.yaw(), l.fromX(), l.fromZ(), 0);
		Vec3 middle = floorMiddle(at, p.getY());
		lineOrigin = middle != null ? middle : new Vec3(l.fromX(), p.getY(), l.fromZ());
		if (route.size() > 1) status("Route: leg " + (leg + 1) + " of " + route.size(), false);
	}

	/**
	 * The current leg's end ahead within {@code range}, as something to stop at: set a little past the crossing, as a stop
	 * ends short of what it's for, so it ends about on the crossing. Null when there's no route or it's further off.
	 */
	private @Nullable Obstruction routeTurn(double range) {
		if (route == null || arrived || leg >= route.size()) return null;
		Highways.Leg l = route.get(leg);
		double left = along(new Vec3(l.toX(), 0, l.toZ())) - along(mc.player.position());
		if (left > range) return null;
		return new Obstruction(Hazard.TURN, Math.max(0, left + STAND_OFF), List.of());
	}

	/** Stopped short of a leg's end: walking on along the lane to it. */
	private void walkToTurn() {
		if (state == State.MINING) stopMining();
		state = State.WALKING;
		spoof(steeredYaw(), 0);
		wantForward = true;
	}

	/** Stopped at a leg's end: the next leg becomes the lane (back onto it as for any lane), or the route's done. */
	private void nextLeg() {
		if (route == null) return;
		stand();
		if (++leg >= route.size()) {
			arrive();
			return;
		}
		startLeg();
		state = State.IDLE;
	}

	/**
	 * The route's end: wait there, or disconnect, as On Arrival says. Route To is emptied, a route being one trip: turned
	 * on again later, Recast flies the lane you face, not back to the same waypoint.
	 */
	private void arrive() {
		arrived = true;
		stand();
		state = State.BLOCKED;
		routeTo.set(NO_ROUTE);
		if (onArrival.get() == OnArrival.DISCONNECT) {
			leave("Arrived");
			return;
		}
		status("Route To: arrived, waiting here", false);
	}

	/**
	 * Highway Snap: the highway within {@link #HIGHWAY_SNAP_RANGE} to your side that runs the way you face (see
	 * {@link Highways}), its own floor found across its line, and the lane down the middle of that floor. Nothing changes
	 * if there's no such highway, or no floor near its line (not built there, or not loaded).
	 */
	private void snapToHighway(double x, double feetY, double z, float yaw) {
		Highways.Near near = Highways.near(x, z, yaw, HIGHWAY_SNAP_RANGE);
		if (near == null) return;
		Vec3 middle = floorMiddle(near, feetY);
		if (middle == null) return;
		lane = Mth.wrapDegrees(near.yaw());
		lineOrigin = middle;
	}

	/**
	 * The middle of the highway's floor across its line at your height: the run of blocks you could stand on across it
	 * (between its rails, or a tunnel's walls), from the one nearest the network's line ({@link #SNAP_SLACK} either way
	 * at most). Across is along z for one running along x or diagonally (as a diagonal's blocks are laid), along x for
	 * one running along z. Of an even run's two middle blocks, the one nearer the network's line; where the floor goes
	 * on past {@link #SNAP_HALF_WIDTH} either way (a crossing, an open plain), the block nearest the line itself.
	 */
	private @Nullable Vec3 floorMiddle(Highways.Near near, double feetY) {
		Vec3 dir = Vec3.directionFromRotation(0, near.yaw());
		boolean acrossX = Math.abs(dir.z) > 0.9;
		int bx = Mth.floor(near.x()), bz = Mth.floor(near.z());
		int start = Integer.MIN_VALUE;
		for (int k = 0; k <= SNAP_SLACK && start == Integer.MIN_VALUE; k++) {
			if (standableAcross(bx, bz, k, acrossX, feetY)) start = k;
			else if (k > 0 && standableAcross(bx, bz, -k, acrossX, feetY)) start = -k;
		}
		if (start == Integer.MIN_VALUE) return null;
		int lo = start, hi = start;
		while (hi - start < SNAP_HALF_WIDTH && standableAcross(bx, bz, hi + 1, acrossX, feetY)) hi++;
		while (start - lo < SNAP_HALF_WIDTH && standableAcross(bx, bz, lo - 1, acrossX, feetY)) lo--;
		int cell;
		if (hi - start >= SNAP_HALF_WIDTH || start - lo >= SNAP_HALF_WIDTH) cell = start;
		else if ((lo + hi) % 2 == 0) cell = (lo + hi) / 2;
		else cell = Math.abs(Math.floorDiv(lo + hi, 2)) <= Math.abs(Math.floorDiv(lo + hi, 2) + 1) ? Math.floorDiv(lo + hi, 2) : Math.floorDiv(lo + hi, 2) + 1;
		return new Vec3((acrossX ? bx + cell : bx) + 0.5, feetY, (acrossX ? bz : bz + cell) + 0.5);
	}

	private boolean standableAcross(int bx, int bz, int k, boolean acrossX, double feetY) {
		return standable(new Vec3((acrossX ? bx + k : bx) + 0.5, feetY, (acrossX ? bz : bz + k) + 0.5), STAND_HEIGHT);
	}

	/**
	 * Between Blocks: from the line through the middle of the blocks to the nearest along their edges, to {@code sign}'s
	 * side. Along x or z, half a block across; on a diagonal (already through their corners) half a block along x, onto
	 * the line through the middles of their edges. Other directions keep the middle.
	 */
	private Vec3 betweenBlocks(int sign) {
		Vec3 across = across();
		float a = Mth.positiveModulo(lane, 90);
		if (a < 1 || a > 89) return new Vec3(Math.round(across.x), 0, Math.round(across.z)).scale(0.5 * sign);
		if (Math.abs(a - 45) < 1) return new Vec3(Math.signum(across.x) * 0.5 * sign, 0, 0);
		return Vec3.ZERO;
	}

	/** Square to the lane, the way {@link #offLine} counts positive. */
	private Vec3 across() {
		Vec3 dir = laneDir();
		return new Vec3(-dir.z, 0, dir.x);
	}

	/**
	 * Something in the lane ahead (a block, a hole) with room beside it: steers round it instead ({@link #round}).
	 * While one goes on, what it goes round isn't in the way; if its way stops being clear, a new one is found from where
	 * you are, or what's ahead is dealt with as usual. Returns what's still to be dealt with.
	 */
	private @Nullable Obstruction steerRound(@Nullable Obstruction ahead, double range) {
		roundSpeedCap = Double.NaN;
		double a = along(mc.player.position()), speed = Math.max(0.5, mc.player.getDeltaMovement().horizontalDistance());
		if (round != null && a >= round.end()) round = null;
		// Round a low ceiling only where a hook flies the hops: Recast's own walk under it, which is flagged less.
		boolean roundable = ahead != null && (ahead.hazard() == Hazard.BLOCKS || ahead.hazard() == Hazard.HOLE || ahead.hazard() == Hazard.CEILING && HOP.hooked());
		if (round != null) {
			if (roundClear(round.kept(), speed, 0)) {
				if (ahead == null || a + ahead.distance() < round.end()) return null;
				// Something further on: the way round it from where this one goes, without coming back to the line first.
				Round next = roundable ? planRound(ahead, range, speed) : null;
				if (next != null) round = next;
				return next != null ? null : ahead;
			}
			Round again = roundable ? planRound(ahead, range, speed) : null;
			if (again != null || ahead == null || canStop(ahead)) {
				round = again;
				return again != null ? null : ahead;
			}
			// Too late to stop for it: the way round is still the best way on.
			return null;
		}
		if (!roundable) return ahead;
		round = planRound(ahead, range, speed);
		if (round == null) slowForRound(ahead, range, speed);
		return round != null ? null : ahead;
	}

	/**
	 * No way round at this speed, but one at a slower one (a diagonal's moves go axis by axis, so the faster, the further
	 * the hitbox's corner swings out towards the rails): the hops wait on the ground while you're faster than that, as
	 * long as a stop begun later still ends short of it, so it's steered round instead of stopped for.
	 */
	private void slowForRound(Obstruction ahead, double range, double speed) {
		// Not with No Durability: letting the glide go at a landing mid-bounce was set back there, again and again, until
		// it counted as stuck (test server); it stops for it as before.
		if (chestSwaps()) return;
		// One fits at this speed, it's only early: it's planned once it's time to ease out to it. Not on a diagonal: from
		// afar one can seem to fit and then not (its rails are staircases, met at another step nearer), and slowing then
		// is too late (it can only start at a landing).
		Vec3 dir = laneDir();
		boolean diagonal = Math.abs(dir.x) > 0.01 && Math.abs(dir.z) > 0.01;
		if (!diagonal && planRound(ahead, range, speed, true) != null) return;
		for (double slower : new double[]{speed * ROUND_SLOWER, Math.max(ROUND_SLOWEST, speed * ROUND_SLOWER * ROUND_SLOWER)}) {
			if (slower >= speed || planRound(ahead, range, slower, true) == null) continue;
			roundSpeedCap = slower;
			return;
		}
	}

	/**
	 * The way round {@code ahead} that leaves the line least, or null if there's none: beside it from just before it to
	 * just after, eased out to that as late as it can be and back as soon as it's past, and clear all the way (see
	 * {@link #roundClear}), with something to land on and room to jump where the hops beside it come down.
	 */
	private @Nullable Round planRound(Obstruction ahead, double range, double speed) {
		return planRound(ahead, range, speed, false);
	}

	/** As above; {@code anyTime}: whether one would fit at all, not only once it's time to ease out to it. */
	private @Nullable Round planRound(Obstruction ahead, double range, double speed, boolean anyTime) {
		Vec3 pos = mc.player.position();
		double a = along(pos), off = offLine(pos), near = a + ahead.distance(), far = obstacleEnd(ahead), top = ahead.hazard() == Hazard.CEILING ? JUMP_TOP : STAND_HEIGHT;
		double margin = (speed > ROUND_FAST ? ROUND_PLAN_ROOM : 0) + (ahead.hazard() == Hazard.CEILING ? ROUND_CEILING_MARGIN : roundMargin(speed));
		List<Double> sides = new ArrayList<>();
		for (double s = -ROUND_MAX_SIDE; s <= ROUND_MAX_SIDE + 1e-6; s += ROUND_STEP) sides.add(s);
		sides.sort(Comparator.comparingDouble((Double s) -> Math.abs(s)).thenComparingDouble(s -> Math.abs(s - off)));
		double[] tried = new double[ROUND_MAX_TRIES];
		int tries = 0;
		boolean sideFound = false;
		sides:
		for (double s : sides) {
			double in = near - ROUND_CLEARANCE, start = Math.max(a, in - easeLength(s - off, speed));
			// Not far enough to ease across without turning harder than steering does.
			if (in - start < easeLength(s - off, speed) * 0.75) continue;
			// Cheapest first, for most sides end here: the stretch it takes up, at this side.
			if (blockedBeside(ahead, s - off, near - a, far - a, top, margin)) continue;
			// The nearest side that could do: nothing more to work out until it's nearly time to ease out to it, or to stop.
			if (!anyTime && !sideFound && ahead.distance() > Math.max(easeLength(s - off, speed) + ROUND_PLAN_EARLY * speed, speed * ROUND_STOP_TICKS + UNLOADED_STAND_OFF)) return null;
			sideFound = true;
			// Sides next to each other pass or fail together: a few, well apart, get the full look.
			for (int i = 0; i < tries; i++) if (Math.abs(s - tried[i]) < ROUND_TRY_STEP) continue sides;
			if (tries == ROUND_MAX_TRIES) break;
			tried[tries++] = s;
			double firstOut = far + ROUND_CLEARANCE;
			// Beside it at this side all the way past it, and whether there's more to stay out for after it.
			Obstruction further = scanAhead(firstOut + ROUND_MAX_HOLD - a, s, margin);
			if (further != null && a + further.distance() < firstOut) continue;
			// Back to the line just past it; a little longer, as a tick's move is long when fast; or, where more stands on
			// the line soon after (a cluster, a second block further on), past that too.
			double out = firstOut;
			for (int more = 0; more <= ROUND_MAX_MORE && !Double.isNaN(out); more++) {
				for (double o = out; o <= out + speed * 2; o += ROUND_HOLD_STEP) {
					Round r = new Round(off, s, start, in, o, o + easeLength(s, speed), top, margin, false);
					if (roundSafe(r, speed, range, a)) return r;
				}
				double next = endOnLine(out, out + easeLength(s, speed) + ROUND_MAX_HOLD, a, off, top, margin);
				out = Double.isNaN(next) ? Double.NaN : next + ROUND_CLEARANCE;
			}
		}
		return ahead.hazard() == Hazard.BLOCKS ? railRound(ahead, range, speed, a, off, near, far) : null;
	}

	/**
	 * With no room to go round it freely, on a straight lane: a gap barely wider than you beside an unbroken rail. Steered
	 * right up against the rail, which holds you there however fast (a side you're touching needs no room to spare).
	 */
	private @Nullable Round railRound(Obstruction ahead, double range, double speed, double a, double off, double near, double far) {
		Vec3 dir = laneDir(), across = across();
		if (Math.abs(dir.x) > 0.01 && Math.abs(dir.z) > 0.01) return null;
		AABB box = mc.player.getBoundingBox();
		double floor = floorY();
		AABB body = new AABB(box.minX, floor + FLOOR_CLEARANCE, box.minZ, box.maxX, floor + STAND_HEIGHT, box.maxZ);
		double past = far + ROUND_CLEARANCE - a;
		for (int sign : new int[]{1, -1}) {
			// How far out the hitbox goes, just past it, before it meets the rail.
			double s = 0;
			while (Math.abs(s) < ROUND_MAX_SIDE && !blocksIn(body.inflate(ROUND_RAIL_ROOM).move(dir.scale(past).add(across.scale(s + sign * ROUND_STEP - off))), null)) s += sign * ROUND_STEP;
			if (Math.abs(s) >= ROUND_MAX_SIDE || Math.abs(s) < ROUND_STEP) continue;
			double in = near - ROUND_CLEARANCE, start = Math.max(a, in - easeLength(s - off, speed)), out = far + ROUND_CLEARANCE;
			if (in - start < easeLength(s - off, speed) * 0.75 || !railUnbroken(body, s - off + sign * ROUND_RAIL_PROBE, start - a, out - a)) continue;
			Round r = new Round(off, s, start, in, out, out + easeLength(s, speed), STAND_HEIGHT, ROUND_RAIL_ROOM, true);
			if (roundSafe(r, speed, range, a)) return r;
		}
		return null;
	}

	/**
	 * Whether something solid stands at foot height all along the lane from {@code from} to {@code to},
	 * {@code sideways} of you.
	 */
	private boolean railUnbroken(AABB body, double sideways, double from, double to) {
		Vec3 dir = laneDir();
		AABB probe = body.setMaxY(body.minY + ROUND_RAIL_HEIGHT).move(across().scale(sideways));
		for (double d = from; d <= to; d += 1) {
			if (!blocksIn(probe.move(dir.scale(d)), null)) return false;
		}
		return true;
	}

	/**
	 * Along the lane, where the next thing on the line itself between {@code from} and {@code limit} ends; NaN if
	 * nothing's there.
	 */
	private double endOnLine(double from, double limit, double a, double off, double top, double margin) {
		Vec3 dir = laneDir();
		AABB box = mc.player.getBoundingBox().move(across().scale(-off));
		double floor = floorY();
		AABB body = new AABB(box.minX - margin, floor + FLOOR_CLEARANCE, box.minZ - margin, box.maxX + margin, floor + top, box.maxZ + margin);
		boolean found = false;
		for (double d = from; d <= limit; d += SWEEP_STEP) {
			boolean blocked = blocksIn(body.move(dir.scale(d - a)), null);
			if (found && !blocked) return d;
			found |= blocked;
		}
		return found ? limit : Double.NaN;
	}

	/**
	 * Whether the hitbox {@code sideways} of where you are meets something between {@code from} and {@code to} along
	 * the lane.
	 */
	private boolean blockedBeside(Obstruction ahead, double sideways, double from, double to, double top, double margin) {
		Vec3 dir = laneDir();
		AABB box = mc.player.getBoundingBox().move(across().scale(sideways));
		double floor = floorY();
		if (ahead.hazard() == Hazard.HOLE) {
			AABB support = new AABB(box.minX, floor - 2, box.minZ, box.maxX, floor - 0.5, box.maxZ);
			for (double d = from; d <= to; d += SWEEP_STEP) {
				if (!blocksIn(support.move(dir.scale(d)), null)) return true;
			}
			return false;
		}
		AABB body = new AABB(box.minX - margin, floor + FLOOR_CLEARANCE, box.minZ - margin, box.maxX + margin, floor + top, box.maxZ + margin);
		for (double d = from; d <= to; d += SWEEP_STEP) {
			if (blocksIn(body.move(dir.scale(d)), null)) return true;
		}
		return false;
	}

	/**
	 * Whether {@code r} is clear whenever within a tick the moves fall (so it stays clear as you go) and a little either
	 * side of it, with something to land on and room to jump where the hops beside it come down.
	 */
	private boolean roundSafe(Round r, double speed, double range, double a) {
		if (!roundClear(r, speed, 0) || !roundClear(r, speed, 0.25) || !roundClear(r, speed, 0.5) || !roundClear(r, speed, 0.75)) return false;
		Round wide = new Round(r.from(), r.side() + ROUND_SLACK, r.start(), r.in(), r.out(), r.end(), r.top(), r.margin(), r.hugsRail());
		Round narrow = new Round(r.from(), r.side() - Math.signum(r.hugsRail() ? r.side() : 1) * ROUND_SLACK, r.start(), r.in(), r.out(), r.end(), r.top(), r.margin(), r.hugsRail());
		if (!r.hugsRail() && (!roundClear(wide, speed, 0) || !roundClear(wide, speed, 0.5))) return false;
		if (!roundClear(narrow, speed, 0) || !roundClear(narrow, speed, 0.5)) return false;
		Obstruction beside = scanAhead(Math.max(range, r.end() - a), r.side(), -0.2);
		// Chunks not here yet past the thing itself are for later: stopped for, or there by then, as on the line.
		return beside == null || a + beside.distance() >= (beside.hazard() == Hazard.UNLOADED ? r.out() : r.end());
	}

	/** The room kept each side going round something: more when fast, where steering follows the way less closely. */
	private static double roundMargin(double speed) {
		return ROUND_MARGIN + Math.max(0, speed - ROUND_FAST) * ROUND_FAST_MARGIN;
	}

	/**
	 * How far along the lane easing {@code across} blocks to the side takes, at {@code speed}: at least a bounce's
	 * cruising speed (a plan made while still gathering speed is flown faster, and an ease planned for the slower speed
	 * would be steeper than steering can follow).
	 */
	private static double easeLength(double across, double speed) {
		return Math.abs(across) / ROUND_EASE * Math.max(speed, ROUND_PLAN_SPEED);
	}

	/** How far along the lane what's ahead ends: past it, the way where you are is clear (or has a floor) again. */
	private double obstacleEnd(Obstruction ahead) {
		Vec3 dir = laneDir();
		AABB box = mc.player.getBoundingBox();
		double floor = floorY();
		AABB body = new AABB(box.minX, floor + FLOOR_CLEARANCE, box.minZ, box.maxX, floor + STAND_HEIGHT, box.maxZ);
		AABB support = new AABB(box.minX, floor - 2, box.minZ, box.maxX, floor - 0.5, box.maxZ);
		AABB headroom = new AABB(box.minX, floor + STAND_HEIGHT, box.minZ, box.maxX, floor + JUMP_TOP, box.maxZ);
		double d = ahead.distance();
		for (int i = 0; i < 64; i++, d += SWEEP_STEP / 2) {
			boolean clear = switch (ahead.hazard()) {
				case HOLE -> blocksIn(support.move(dir.scale(d)), null);
				case CEILING -> !blocksIn(headroom.move(dir.scale(d)), null);
				default -> !blocksIn(body.move(dir.scale(d)), null);
			};
			if (clear) break;
		}
		return along(mc.player.position()) + d;
	}

	/**
	 * Whether {@code round}'s way is clear, tick by tick from where you are at {@code speed} (the first tick only
	 * {@code phase} of one): the hitbox (with room to spare) through each tick's move, and on a diagonal through the
	 * corner it takes (see {@link #cornerSafe}): the way you're easing to the side if you are (that's the larger half
	 * then), either way otherwise (the yaw picks one).
	 */
	private boolean roundClear(Round round, double speed, double phase) {
		var p = mc.player;
		Vec3 pos = p.position(), dir = laneDir(), across = across();
		double a0 = along(pos), off0 = offLine(pos), floor = floorY();
		AABB box = p.getBoundingBox();
		double margin = round.margin();
		AABB body = new AABB(box.minX - margin, floor + FLOOR_CLEARANCE, box.minZ - margin, box.maxX + margin, floor + round.top(), box.maxZ + margin);
		double offPrev = off0, aPrev = a0;
		for (double a = a0 + (phase > 0 ? phase * speed : speed); aPrev < round.end(); aPrev = a, a += speed) {
			// Behind the way (steering follows it a little late), it catches up only as fast as a glide moves across.
			double offNext = offPrev + Mth.clamp(round.offAt(a) - offPrev, -ROUND_MAX_ACROSS, ROUND_MAX_ACROSS);
			Vec3 from = dir.scale(aPrev - a0).add(across.scale(offPrev - off0)), to = dir.scale(a - a0).add(across.scale(offNext - off0));
			double mx = to.x - from.x, mz = to.z - from.z;
			AABB at = body.move(from);
			boolean xFirst = !blocksIn(at.expandTowards(mx, 0, 0), null) && !blocksIn(at.move(mx, 0, 0).expandTowards(0, 0, mz), null);
			boolean zFirst = !blocksIn(at.expandTowards(0, 0, mz), null) && !blocksIn(at.move(0, 0, mz).expandTowards(mx, 0, 0), null);
			double lead = Math.abs(mx) - Math.abs(mz);
			if (lead > CORNER_MARGIN ? !xFirst : lead < -CORNER_MARGIN ? !zFirst : !xFirst && !zFirst) return false;
			offPrev = offNext;
		}
		return true;
	}

	/** How far {@code pos} is along the lane from where it was fixed. */
	private double along(Vec3 pos) {
		Vec3 dir = laneDir();
		return (pos.x - lineOrigin.x) * dir.x + (pos.z - lineOrigin.z) * dir.z;
	}

	/** How far {@code pos} is to the side of the lane's line (positive the way yaw turns). */
	private double offLine(Vec3 pos) {
		Vec3 dir = laneDir();
		return (pos.x - lineOrigin.x) * -dir.z + (pos.z - lineOrigin.z) * dir.x;
	}

	/** The point {@code t} blocks along the line, at the lane's height. */
	private Vec3 pointOnLine(double t) {
		Vec3 dir = laneDir();
		return new Vec3(lineOrigin.x + dir.x * t, Double.isNaN(laneY) ? floorY() : laneY, lineOrigin.z + dir.z * t);
	}

	/** The height you bounce off: where you last landed. */
	private double floorY() {
		return Double.isNaN(groundY) ? lineOrigin.y : groundY;
	}

	/**
	 * The flight yaw: the lane's, turned a little back towards its line when you've drifted to the side, by as much as
	 * brings you back without overshooting (the sideways speed you already have counts against it).
	 */
	private float steeredYaw() {
		if (terrain()) return mc.player.getYRot();
		Vec3 dir = laneDir(), v = mc.player.getDeltaMovement();
		Vec3 pos = mc.player.position();
		double a = along(pos), off = offLine(pos) - (round != null ? round.offAt(a) : 0);
		boolean hard = round != null || Math.abs(off) > ROUND_FROM;
		double gain = hard ? ROUND_GAIN : STEER_GAIN, most = hard ? ROUND_MAX_SPEED : STEER_MAX_SPEED;
		float turn = hard ? ROUND_MAX_TURN : STEER_MAX_TURN;
		double sideways = v.x * -dir.z + v.z * dir.x, forwards = Math.max(0.5, v.x * dir.x + v.z * dir.z);
		// Steering round, the way's own drift to the side as well (so it's followed, not chased).
		double want = (round != null ? round.slopeAt(a) * forwards : 0) + Mth.clamp(-off * gain, -most, most);
		double aim = want + (want - sideways) * (hard ? ROUND_DAMPING : STEER_DAMPING);
		return lane + Mth.clamp((float) Math.toDegrees(Math.atan2(aim, forwards)), -turn, turn);
	}

	/**
	 * On a diagonal, a tick's move goes along x and along z one after the other (the larger first), so the hitbox takes
	 * the corner of an L, up to a block or more to the side of the straight way at a bounce's speed: onto something
	 * beside the lane, or a rail, which stops that half of the move. Which way it turns the corner is the yaw's to choose
	 * (the glide turns your speed towards where you look), so when only one way is clear, {@code yaw} is turned (as
	 * little as does it, for that tick) to the side that makes it the move's larger half.
	 */
	private float cornerSafe(float yaw, boolean ground) {
		var p = mc.player;
		Vec3 dir = laneDir();
		if (terrain() || Math.abs(Math.abs(dir.x) - Math.abs(dir.z)) > 0.05) return yaw;
		Vec3 v = p.getDeltaMovement();
		double vy = ground ? JUMP_POWER : v.y;
		AABB box = p.getBoundingBox().deflate(1e-4);
		box = box.move(0, Math.max(vy, groundY - box.minY + 1e-4), 0);
		double dx = v.x, dz = v.z;
		boolean xFirst = p.level().noCollision(p, box.expandTowards(dx, 0, 0)) && p.level().noCollision(p, box.move(dx, 0, 0).expandTowards(0, 0, dz));
		boolean zFirst = p.level().noCollision(p, box.expandTowards(0, 0, dz)) && p.level().noCollision(p, box.move(0, 0, dz).expandTowards(dx, 0, 0));
		if (xFirst == zFirst) return yaw;
		// The move's halves once the glide has turned your speed a tenth of the way towards where you look (and the
		// jump's push, on the ground): find the nearest yaw that makes the clear way's first half the larger, with room.
		double speed = Math.hypot(dx, dz) + (ground ? JUMP_PUSH : 0);
		for (float turn = 0; turn <= CORNER_MAX_TURN; turn += 0.5f) {
			for (float t : new float[]{yaw + turn, yaw - turn}) {
				Vec3 look = Vec3.directionFromRotation(0, t);
				double nx = dx * 0.9 + look.x * speed * 0.1 + (ground ? look.x * JUMP_PUSH : 0);
				double nz = dz * 0.9 + look.z * speed * 0.1 + (ground ? look.z * JUMP_PUSH : 0);
				double lead = Math.abs(nx) - Math.abs(nz);
				if (xFirst ? lead > CORNER_MARGIN : -lead > CORNER_MARGIN) return t;
			}
		}
		return yaw;
	}

	/** How far along the lane the chunks are loaded from where you are, blocks, up to {@code limit}. */
	private double roadAhead(double limit) {
		Vec3 pos = mc.player.position(), dir = laneDir();
		double road = 0;
		while (road < limit && road < ROAD_MAX && loaded(pos.add(dir.scale(road)))) road += 8;
		return road;
	}

	/** The road a stop from {@code speed} needs and {@link #ROAD_CUSHION} more, or all a view distance can ever show. */
	private double roadWanted(double speed) {
		return Math.min(speed * ROAD_STOP_TICKS + UNLOADED_STAND_OFF + ROAD_CUSHION, mc.options.getEffectiveRenderDistance() * 16.0 - 8);
	}

	private void sampleRoad() {
		long now = mc.level.getGameTime();
		// Back from a stop: while you stood, the end of the road stood too, and says nothing about how fast it's sent.
		if (!roadEnds.isEmpty() && now - (long) roadEnds.peekLast()[1] > ROAD_SAMPLE_TICKS * 3) roadEnds.clear();
		if (!roadEnds.isEmpty() && now - (long) roadEnds.peekLast()[1] < ROAD_SAMPLE_TICKS) return;
		roadEnds.addLast(new double[]{along(mc.player.position()) + roadAhead(ROAD_MAX), now});
		while (now - (long) roadEnds.peekFirst()[1] > ROAD_WINDOW_TICKS) roadEnds.removeFirst();
	}

	/** How fast the end of the loaded road has been moving along the lane, blocks a tick; NaN until there's enough to tell. */
	private double roadSpeed() {
		if (roadEnds.size() < 2) return Double.NaN;
		double[] first = roadEnds.peekFirst(), last = roadEnds.peekLast();
		return last[1] - first[1] < ROAD_MIN_SPAN_TICKS ? Double.NaN : (last[0] - first[0]) / (last[1] - first[1]);
	}

	/**
	 * Extra ticks to stay on the ground this landing, so the bounce settles at what the server sends instead of stopping at
	 * the end of what's loaded and starting again from nothing: none with road enough, or with it coming faster than you're
	 * going (it grows back by itself); more the shorter it is for the speed, and the further you're outrunning it.
	 */
	private int paceTicks() {
		// Without No Durability (or a hook flying the hops) the server glides you on the ground meanwhile, which is flagged.
		if (terrain() || !chestSwaps() && !HOP.hooked()) return 0;
		double speed = mc.player.getDeltaMovement().horizontalDistance(), wanted = roadWanted(speed), road = roadAhead(wanted), sending = roadSpeed();
		if (road >= wanted || speed < 0.1 || speed <= sending) return 0;
		double over = Double.isNaN(sending) ? 0 : speed - sending;
		return Math.min(PACE_MAX_TICKS, 1 + (int) ((wanted - road) / (speed * PACE_TICKS_SHORT) + over * PACE_TICKS_OVER));
	}

	/**
	 * Whether how long a landing stays on the ground is free to choose: the server gliding you meanwhile is flagged
	 * otherwise.
	 */
	private boolean timedHops() {
		return !terrain() && (chestSwaps() || HOP.hooked());
	}

	/**
	 * The ticks to stay on the ground, as near to {@code pace} as keeps to the floor and brings the hop down clear of a
	 * hole: a few ticks more or less moves the landing a few blocks. If none does, as many of {@code pace} as stay on
	 * the floor.
	 */
	private int timedPace(int pace) {
		if (!timedHops()) return pace;
		int furthest = 0;
		for (int off = 0; off <= PACE_MAX_TICKS * 2; off++) {
			int wait = pace + ((off & 1) == 0 ? off / 2 : -(off + 1) / 2);
			if (wait < 0 || wait > PACE_MAX_TICKS) continue;
			double[] m = {Math.max(0, mc.player.getDeltaMovement().dot(laneDir())), 0};
			double slid = 0;
			for (int i = 0; i < wait; i++) slid += glide(m);
			if (!floorThrough(0, slid)) continue;
			if (wait <= pace) furthest = Math.max(furthest, wait);
			m[0] += JUMP_PUSH;
			m[1] = JUMP_POWER;
			double d = slid, land = slid;
			for (int i = 0; i <= hopAir; i++) {
				land = d;
				d += glide(m);
			}
			if (floorThrough(land - TOUCHDOWN_MARGIN, land + TOUCHDOWN_MARGIN + TOUCHDOWN_ERROR * land)) return wait;
		}
		return furthest;
	}

	/** Whether there's something to come down on all the way from {@code from} to {@code to} along the lane. */
	private boolean floorThrough(double from, double to) {
		return Double.isNaN(gapBetween(from, to));
	}

	/** How far along the lane the first gap in the floor is, from {@code from} to {@code to}; NaN if there's none. */
	private double gapBetween(double from, double to) {
		for (double d = Math.max(0, from); d <= to; d += SWEEP_STEP / 2) if (!floorAt(d)) return d;
		return Double.NaN;
	}

	/** Whether {@code d} along the lane has anything under the hitbox within two blocks down, in a chunk that's arrived. */
	private boolean floorAt(double d) {
		Vec3 at = laneDir().scale(d);
		if (!loaded(mc.player.position().add(at))) return false;
		AABB box = mc.player.getBoundingBox();
		double floor = floorY();
		return blocksIn(new AABB(box.minX, floor - 2, box.minZ, box.maxX, floor - 0.5, box.maxZ).move(at), null);
	}

	/** Whether the gap at {@code d} is one a hop can be timed over: floor again close by on both sides. */
	private boolean shortGap(double d) {
		double back = d, on = d;
		while (d - back <= SHORT_GAP && !floorAt(back)) back -= SWEEP_STEP / 2;
		while (on - back <= SHORT_GAP && !floorAt(on)) on += SWEEP_STEP / 2;
		return on - back <= SHORT_GAP;
	}

	/** Whether the bounce is on its way to a stop. */
	public boolean stopping() {
		return state == State.BRAKING;
	}

	/**
	 * Ticks of travel at your speed before a held glide stop would carry you into a chunk the anti-cheat doesn't count
	 * yet (see GlideHold.chunkKnown): a hop that keeps the stop held longer has it let go first, and the glide with it.
	 * {@link Integer#MAX_VALUE} with nothing held, or more than 40 ticks of room.
	 */
	public int holdRoom() {
		if (mc.player == null || !Myriad.elytra().glideHold().clearHeld(this)) return Integer.MAX_VALUE;
		Vec3 p = mc.player.position(), v = mc.player.getDeltaMovement();
		for (int t = 1; t <= HOLD_ROOM_MAX; t++) {
			if (!Myriad.elytra().glideHold().chunkKnown(p.x + v.x * t, p.z + v.z * t)) return t - 1;
		}
		return Integer.MAX_VALUE;
	}

	/** Whether there's road to go faster into: loaded well past what a stop needs, and arriving about as fast as you're going. */
	public boolean roadToSpare() {
		if (mc.player == null || terrain()) return false;
		double speed = mc.player.getDeltaMovement().horizontalDistance(), wanted = roadWanted(speed), sending = roadSpeed();
		return roadAhead(wanted) >= wanted && !(speed > sending + ROAD_SPEED_MARGIN);
	}

	/** How far ahead to watch: enough to stop from this speed. */
	private double lookAhead() {
		Vec3 v = mc.player.getDeltaMovement();
		return LOOK_AHEAD + Math.sqrt(v.x * v.x + v.z * v.z) * LOOK_AHEAD_TICKS;
	}

	// ---- mining ---------------------------------------------------------------------------------------------------

	private void mine(BlockPos pos) {
		BlockState block = mc.level.getBlockState(pos);
		boolean again = pos.equals(mining);
		portalWait = again ? portalWait + 1 : 0;
		if (isPortal(block)) {
			// Once, and again every half second while it's still there.
			if (again && portalWait % 10 != 0) return;
			// Portals break instantly server-side but not client-side: send the dig directly.
			Direction face = Direction.getApproximateNearest(-laneDir().x, 0, -laneDir().z);
			Packets.sendSequenced(seq -> new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face, seq));
			Packets.sendSequenced(seq -> new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face, seq));
			Interactions.swing(InteractionHand.MAIN_HAND);
		} else {
			// The breaking service picks the tool, faces the block and swings, with Grim's timing.
			Myriad.breaking().breakBlock(this, pos, Rotations.PRIORITY_HIGH, Breaking.Options.PACKET.withRotate(true));
		}
		mining = pos.immutable();
	}

	private void stopMining() {
		mining = null;
		Myriad.breaking().cancel(this);
	}

	/**
	 * The first thing in the lane within {@code range}: blocks the player's hitbox would run into sliding along it (a
	 * little narrower than the hitbox, so brushing a wall doesn't count; from just above the floor to a standing
	 * player's height), chunks that haven't loaded, and, where the hops ahead come down ({@link #touchdowns}), nothing
	 * to land on for two blocks down (a hole you'd land in and not hop out of) or a ceiling low enough for the jump to
	 * hit. A hole or a low ceiling that the hops pass over isn't in the way. A ceiling is walked under rather than
	 * mined; it's what's ahead unless one of the others comes just after it. Null if it's clear.
	 */
	private Obstruction scanAhead(double range, double sideways, double widen) {
		Vec3 dir = laneDir(), step = dir.scale(SWEEP_STEP);
		AABB box = mc.player.getBoundingBox();
		// Along the lane from where you are; or from this far to the side of its line (where you're steering to).
		if (!Double.isNaN(sideways)) box = box.move(across().scale(sideways - offLine(mc.player.position())));
		double floor = floorY();
		// The hitbox widened by {@code widen} each side (narrowed, if less than 0).
		AABB body = new AABB(box.minX - widen, floor + FLOOR_CLEARANCE, box.minZ - widen, box.maxX + widen, floor + STAND_HEIGHT, box.maxZ + widen);
		Obstruction first = null;
		List<BlockPos> hits = new ArrayList<>();
		for (double d = 0; d <= range && first == null; d += SWEEP_STEP) {
			Vec3 at = dir.scale(d);
			if (!loaded(mc.player.position().add(at))) first = new Obstruction(Hazard.UNLOADED, d, List.of());
			else if (blocksIn(body.move(at).expandTowards(step), hits)) {
				Vec3 eye = mc.player.getEyePosition();
				hits.sort(Comparator.comparingDouble(pos -> pos.distToCenterSqr(eye)));
				first = new Obstruction(Hazard.BLOCKS, d, hits);
			}
		}
		// A landing needs something to stand on within two blocks down, anywhere under the hitbox: a dip a block deep it
		// hops out of, and stopping for each (they're everywhere on worn highways) costs more than the rare landing in
		// one. A hop's start rises standing.
		AABB support = new AABB(box.minX, floor - 2, box.minZ, box.maxX, floor - 0.5, box.maxZ);
		AABB headroom = new AABB(body.minX, floor + STAND_HEIGHT, body.minZ, body.maxX, floor + JUMP_TOP, body.maxZ);
		Obstruction ceiling = null;
		// Stopped: anywhere near. (Bouncing, not where you are: in the air over a hole is how a hop passes it.)
		double start = state == State.BOUNCING ? 0 : Math.min(START_SPAN, range);
		for (double d = 0; state != State.BOUNCING && d <= start; d += SWEEP_STEP / 2) {
			if (first != null && d > first.distance()) break;
			// Not here yet, you can't tell it's a hole: just after joining, the ground you're on hasn't come.
			if (!loaded(mc.player.position().add(dir.scale(d)))) first = new Obstruction(Hazard.UNLOADED, d, List.of());
			else if (!blocksIn(support.move(dir.scale(d)), null)) first = new Obstruction(Hazard.HOLE, d, List.of());
			else if (ceiling == null && blocksIn(headroom.move(dir.scale(d)), null)) ceiling = new Obstruction(Hazard.CEILING, d, List.of());
		}
		// Where the hops come down is only known while they go on; stopped, what's near is what counts.
		for (Touchdown down : state == State.BOUNCING ? touchdowns(range) : List.<Touchdown>of()) {
			double back = down.exact() ? 0 : TOUCHDOWN_MARGIN, on = down.exact() ? 0 : TOUCHDOWN_MARGIN + TOUCHDOWN_ERROR * down.land();
			if (first != null && down.land() - back > first.distance()) break;
			// Under the landing; and on to the jump when it waits on the ground (it slides there), not otherwise.
			double until = hopGround > 1 ? down.takeoff() : down.land();
			for (double d = Math.max(start, down.land() - back); d <= until + on; d += SWEEP_STEP / 2) {
				if (blocksIn(support.move(dir.scale(d)), null)) continue;
				// Ground that hasn't come isn't a hole, only road that's still on its way.
				Hazard under = loaded(mc.player.position().add(dir.scale(d))) ? Hazard.HOLE : Hazard.UNLOADED;
				// A hole a hop's timing can clear (see timedPace) is settled at the landing before it.
				if (under == Hazard.HOLE && Double.isNaN(sideways) && timedHops() && shortGap(d)) continue;
				// Where the floor ends, not just where this hop would have come down in the gap: a stop has to end before that.
				double edge = d;
				if (under == Hazard.HOLE) while (edge > 0 && !blocksIn(support.move(dir.scale(edge - SWEEP_STEP / 2)), null)) edge -= SWEEP_STEP / 2;
				if (first == null || edge < first.distance()) first = new Obstruction(under, edge, List.of());
				break;
			}
			for (double d = Math.max(start, down.takeoff() - back); ceiling == null && d <= down.risen() + on; d += SWEEP_STEP / 2) {
				if (blocksIn(headroom.move(dir.scale(d)), null)) ceiling = new Obstruction(Hazard.CEILING, d, List.of());
			}
		}
		if (ceiling != null && (first == null || first.distance() > ceiling.distance() + UNDER_LOOK_AHEAD)) return ceiling;
		return first;
	}

	/**
	 * Where a hop ahead comes down, along the lane from where you are: where it lands (where the landing tick's move
	 * starts: it comes down before it goes on), where the jump after it leaves the ground (where that move ends, and
	 * further on when it waits there a tick or more) and where it has risen to its top, standing ({@link #RISE_TICKS}
	 * after). Exact for the landing you're standing on now.
	 */
	private record Touchdown(double land, double takeoff, double risen, boolean exact) {
	}

	/**
	 * The hops ahead, out to {@code range}: each as many ticks in the air and on the ground as the last (a glide climbs
	 * and falls the same at any speed), flown tick by tick as the glide's own maths has it (see {@link #glide}): the
	 * jump's push, the glide's drag, and the push forward as it levels out.
	 */
	private List<Touchdown> touchdowns(double range) {
		var p = mc.player;
		Vec3 v = p.getDeltaMovement(), dir = laneDir();
		double[] m = {Math.max(0, v.x * dir.x + v.z * dir.z), v.y};
		// A move goes down (or up) first and along after: a landing comes down where its tick's move starts.
		double d = 0, land = 0;
		boolean standing = p.onGround();
		for (int i = standing ? 0 : Math.max(1, hopAir - airTicks); i > 0; i--) {
			land = d;
			d += glide(m);
		}
		List<Touchdown> downs = new ArrayList<>();
		while (land <= range) {
			double landed = land;
			for (int i = 1; i < hopGround; i++) d += glide(m);
			double takeoff = d, risen = d;
			m[0] += JUMP_PUSH;
			m[1] = JUMP_POWER;
			for (int i = 0; i <= hopAir; i++) {
				land = d;
				d += glide(m);
				if (i < RISE_TICKS) risen = d;
			}
			downs.add(new Touchdown(landed, takeoff, risen, standing && downs.isEmpty()));
		}
		return downs;
	}

	/**
	 * One tick of a glide along the lane, {@code motion} being the speed along it and the vertical speed: at the pitch
	 * Recast flies (diving while rising, levelled out once falling; the last pitch flown, if a hook flies it otherwise).
	 * Returns how far along it went.
	 */
	private double glide(double[] motion) {
		double pitch = HOP.hooked() ? flownPitch : motion[1] > DIVE_UNTIL_Y ? 90 : 4;
		double cos = Math.cos(Math.toRadians(pitch)), lift = cos * cos;
		motion[1] += mc.player.getGravity() * (-1 + lift * 0.75);
		if (motion[1] < 0) {
			double push = motion[1] * -0.1 * lift;
			motion[0] += push;
			motion[1] += push;
		}
		motion[0] *= GLIDE_DRAG;
		motion[1] *= 0.98;
		return motion[0];
	}

	/**
	 * On terrain, the first thing within {@code range} where you look that a hop can't take: the ground there more than a
	 * block above what came before it, or something in the way above it up to a standing player's height (a wall, a
	 * tree, an overhang), the ground more than {@link #DROP_MAX} below (a fall would hurt), water or lava, or chunks that
	 * haven't loaded. Followed from one sample to the next, a little narrower than your hitbox, so a slope of steps is
	 * climbed one at a time. Notes the first step up worth a hop in {@link #rise}. Null if it's clear.
	 */
	private Obstruction scanTerrain(double range) {
		rise = null;
		Vec3 dir = laneDir();
		AABB box = mc.player.getBoundingBox();
		double floor = floorY(), top = floor;
		for (double d = SWEEP_STEP; d <= range; d += SWEEP_STEP) {
			Vec3 at = dir.scale(d);
			if (!loaded(mc.player.position().add(at))) return new Obstruction(Hazard.UNLOADED, d, List.of());
			AABB column = new AABB(box.minX + 0.2, top, box.minZ + 0.2, box.maxX - 0.2, top, box.maxZ - 0.2).move(at.x, 0, at.z);
			double ground = groundIn(column, top - DROP_MAX, top + STEP_MAX);
			if (Double.isNaN(ground) || fluidIn(column, ground)) return new Obstruction(Hazard.HOLE, d, List.of());
			List<BlockPos> hits = new ArrayList<>();
			if (blocksIn(new AABB(column.minX, ground + 0.05, column.minZ, column.maxX, ground + STAND_HEIGHT, column.maxZ), hits)) {
				return new Obstruction(Hazard.BLOCKS, d, hits);
			}
			if (rise == null && ground - floor >= STEP_ASSIST) rise = new Rise(d, ground - floor);
			top = ground;
		}
		return null;
	}

	/**
	 * The highest top of anything to stand on under {@code column}'s footprint, from {@code low} to {@code high}; NaN
	 * if none.
	 */
	private double groundIn(AABB column, double low, double high) {
		double best = Double.NaN;
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(column.minX, low - 1, column.minZ), BlockPos.containing(column.maxX, high, column.maxZ))) {
			BlockState state = mc.level.getBlockState(pos);
			if (state.isAir()) continue;
			for (AABB part : state.getCollisionShape(mc.level, pos).toAabbs()) {
				AABB b = part.move(pos);
				if (b.maxX <= column.minX || b.minX >= column.maxX || b.maxZ <= column.minZ || b.minZ >= column.maxZ) continue;
				if (b.maxY < low || b.maxY > high + 1e-6) continue;
				if (Double.isNaN(best) || b.maxY > best) best = b.maxY;
			}
		}
		return best;
	}

	/** Water or lava standing on the ground at {@code ground} under {@code column}. */
	private boolean fluidIn(AABB column, double ground) {
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(column.minX, ground, column.minZ), BlockPos.containing(column.maxX, ground + 0.9, column.maxZ))) {
			if (!mc.level.getFluidState(pos).isEmpty()) return true;
		}
		return false;
	}

	/**
	 * On terrain, rising over the step ahead: it's within this hop's reach, and you're not yet over its top. The hop then
	 * rises without the dive (which turns height into speed) until you are: above the step's top from its third tick or
	 * so to its eleventh.
	 */
	private boolean climbing() {
		if (!terrain() || rise == null) return false;
		Vec3 v = mc.player.getDeltaMovement();
		return rise.distance() <= Math.hypot(v.x, v.z) * CLIMB_TICKS + 1 && mc.player.getY() < floorY() + rise.height() + CLIMB_MARGIN;
	}

	/**
	 * On terrain, standing, whether to let a tick go by without jumping because of the step ahead. A jump now has to be
	 * high enough by the time it reaches the step's face: it rises about 0.42, 0.75, 1.0 and 1.17 blocks in its first
	 * four ticks while you cover a tick's travel each (with the sprint jump's push), and the face can be most of a sample
	 * nearer than where it was found. Too close, it waits, sliding slower, until it can go up; slow enough, a jump goes up
	 * the face. And when the step is beyond a climb's reach, an ordinary hop now (about ten ticks, gaining a little speed)
	 * mustn't land too close to climb it from: then too it lets a tick go by, landing the next hop further on.
	 */
	private boolean holdBackForStep() {
		if (!terrain() || rise == null || !mc.player.onGround()) return false;
		Vec3 v = mc.player.getDeltaMovement();
		double speed = Math.hypot(v.x, v.z);
		if (speed < 0.15) return false;
		double d = rise.distance();
		if (!climbable(d, speed)) return true;
		if (d <= (speed + JUMP_PUSH) * CLIMB_TICKS) return false;
		double landed = d - (speed + JUMP_PUSH) * HOP_TICKS;
		return landed > 0 && landed <= (speed + HOP_GAIN + JUMP_PUSH) * CLIMB_TICKS && !climbable(landed, speed + HOP_GAIN);
	}

	/** Whether a jump now at {@code speed} rises over the step {@code distance} ahead before reaching it. */
	private boolean climbable(double distance, double speed) {
		double h = rise.height();
		int ticks = h <= 0.42 ? 1 : h <= 0.75 ? 2 : h <= 1.0 ? 3 : 4;
		return distance - 0.7 >= (speed + JUMP_PUSH) * ticks;
	}

	/** Whether anything in {@code box} is in the way (see {@link #obstructs}); each such block is added to {@code hits}. */
	private boolean blocksIn(AABB box, List<BlockPos> hits) {
		boolean any = false;
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
			if (!obstructs(pos, box)) continue;
			if (hits == null) return true;
			hits.add(pos.immutable());
			any = true;
		}
		return any;
	}

	private boolean loaded(Vec3 pos) {
		// The chunk source's answer: ClientLevel's own hasChunk is always true.
		return mc.level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(pos.x), SectionPos.blockToSectionCoord(pos.z));
	}

	/**
	 * Whether the block at {@code pos} is something to clear: an end portal or gateway (they take you at once), a cobweb
	 * (no collision, but it stops you dead), or a collision shape that meets {@code box}. A nether portal isn't: it takes
	 * you only after you've stood in it a while, so a bounce goes through (nowhere in one is a place to stand, though:
	 * {@link #standable}, and Baritone never walks you into one).
	 */
	private boolean obstructs(BlockPos pos, AABB box) {
		if (PASS_THROUGH.hooked() && Boolean.TRUE.equals(PASS_THROUGH.call(this, pos.immutable(), p -> false))) return false;
		BlockState state = mc.level.getBlockState(pos);
		if (state.is(Blocks.NETHER_PORTAL)) return false;
		if (isPortal(state) || state.is(Blocks.COBWEB)) return true;
		if (state.isAir() || !state.getFluidState().isEmpty()) return false;
		return state.getCollisionShape(mc.level, pos).toAabbs().stream().anyMatch(part -> part.move(pos).intersects(box));
	}

	private static boolean isPortal(BlockState state) {
		return state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY);
	}
}