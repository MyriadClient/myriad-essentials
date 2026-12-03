package dev.myriadclient.essentials.modules.world.highway;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.build.Blueprint;
import dev.myriadclient.api.build.Build;
import dev.myriadclient.api.build.Target;
import dev.myriadclient.api.event.Priority;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.InputEvent;
import dev.myriadclient.api.event.events.RenderEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.item.ItemInfo;
import dev.myriadclient.api.job.Job;
import dev.myriadclient.api.job.JobContext;
import dev.myriadclient.api.job.MaterialSource;
import dev.myriadclient.api.job.Progress;
import dev.myriadclient.api.job.Step;
import dev.myriadclient.api.job.Steps;
import dev.myriadclient.api.job.Why;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Modules;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.network.Packets;
import dev.myriadclient.api.service.AntiCheat;
import dev.myriadclient.api.service.PacketLimits;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import dev.myriadclient.api.render.RenderSettings;
import dev.myriadclient.api.service.Breaking;
import dev.myriadclient.api.service.BreakingSettings;
import dev.myriadclient.api.service.Building;
import dev.myriadclient.api.service.Placement;
import dev.myriadclient.api.service.PlacementSettings;
import dev.myriadclient.api.service.Rotations;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.setting.IntSetting;
import dev.myriadclient.api.setting.RegistryListSetting;
import dev.myriadclient.api.setting.RegistrySetting;
import dev.myriadclient.api.setting.SettingGroup;
import dev.myriadclient.api.util.TickCached;
import dev.myriadclient.essentials.modules.movement.elytra.ElytraFly;
import dev.myriadclient.essentials.util.BuildPlanRenderer;
import dev.myriadclient.essentials.util.Highways;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Builds a highway as you go along it, through the building service: a blueprint worked out each tick for the stretch
 * around you (the floor, a rail each side, the room above cleared), which it breaks and places as the server takes it,
 * while you walk on (on your own, or with Walk) as the way ahead is done.
 * <ul>
 *   <li>Pave lays a floor of Block with a rail of it each side, breaking whatever's in the way (netherrack, a griefer's
 *   blocks, a floor of anything else). Dig cuts the room through and leaves the floor as it is, filling its holes.</li>
 *   <li>Lava beside the room, over it or in it is walled off with Filler before anything holding it back is broken.</li>
 *   <li>On 2b2t's Nether highways (Highway Snap) the lane follows the highway you start on or beside, across its own floor
 *   where one's laid; a rail isn't put down across another highway's floor where they cross.</li>
 *   <li>Walking waits while the floor two blocks ahead or anything at or around you isn't done, while lava's ahead, and
 *   while you eat; your own keys take over whenever you press one.</li>
 *   <li>Running out of Block or Filler, or of pickaxes, it restocks: from the shulker boxes you carry, then (obsidian)
 *   by breaking spare ender chests into it, then from shulker boxes in your ender chest.</li>
 *   <li>Over a stretch that's already finished, Elytra Fly's Recast bounces you on to where building starts again.</li>
 * </ul>
 */
public class HighwayBuilder extends Module {
	public enum Mode {
		PAVE, DIG
	}

	private final EnumSetting<Mode> mode = sgGeneral.oneOf("Build", Mode.PAVE).description("Pave: a floor of Block with a rail of it along each side, "
		+ "breaking whatever's in the way. Dig: a tunnel, its floor left as it is, holes in it filled with Filler.").build();
	private final RegistrySetting<Block> block = sgGeneral.block("Block", Blocks.OBSIDIAN).description("What the floor and rails are made of.")
		.filter(b -> b.asItem() != Items.AIR).visible(() -> mode.get() == Mode.PAVE).build();
	private final IntSetting width = sgGeneral.integer("Width").description("How many blocks wide the floor is (rails go outside it). On a diagonal, "
		+ "2 × Width + 1 rows of blocks, about as much room to walk. 2b2t's axis highways and rings are 4, its grid roads 3.")
		.defaultValue(4).range(1, 9).build();
	private final IntSetting height = sgGeneral.integer("Height").description("How many blocks of room above the floor are cleared.")
		.defaultValue(3).range(2, 6).build();
	private final BoolSetting rails = sgGeneral.bool("Rails").description("A rail of Block along each side of the floor, at your feet's height.")
		.defaultValue(true).visible(() -> mode.get() == Mode.PAVE).build();
	private final BoolSetting walk = sgGeneral.bool("Walk").description("Walk along on your own as the way ahead is done. Off: you walk, and it "
		+ "builds around you. Either way, pressing a movement key yourself takes over while you hold it.").defaultValue(true).build();
	private final BoolSetting highwaySnap = sgGeneral.bool("Highway Snap").description("On 2b2t's Nether highways (the network netherhighways.org "
		+ "maps): the lane follows the highway you start on or beside, the way it runs, across its own floor where one's laid. Off: the lane runs "
		+ "the way you face (to 45°) from where you stand.").defaultValue(true).build();
	private final RegistryListSetting<Block> filler = sgGeneral.blocks("Filler").description("Blocks for filling holes and walling off lava.")
		.defaultValue(Blocks.NETHERRACK, Blocks.COBBLESTONE, Blocks.COBBLED_DEEPSLATE, Blocks.BLACKSTONE, Blocks.BASALT, Blocks.END_STONE)
		.filter(b -> b.asItem() != Items.AIR).build();
	private final BoolSetting throwJunk = sgGeneral.bool("Throw Out Junk").description("Once your inventory's nearly full, throws out the "
		+ "Filler blocks you've mined past the two fullest stacks (kept for filling), facing back along the highway so you don't walk over "
		+ "them.").defaultValue(true).build();
	private final BoolSetting rotate = sgGeneral.bool("Rotate").description("Face each block before placing or breaking it, and click only faces you "
		+ "can see, for servers that check where you look. 2b2t doesn't need it.").build();

	private final SettingGroup sgBuild = settings.group("Building");
	private final PlacementSettings placing = new PlacementSettings(sgBuild, true);
	private final BreakingSettings breaking = new BreakingSettings(sgBuild);

	private final SettingGroup sgRestock = settings.group("Restock");
	private final BoolSetting restock = sgRestock.bool("Restock").description("When Block or Filler runs out, or your last pickaxe: more from the "
		+ "sources below, in their order, then carry on.").defaultValue(true).build();
	private final BoolSetting fromShulkers = sgRestock.bool("From Shulker Boxes").description("From the shulker boxes you carry.")
		.defaultValue(true).visible(restock::get).build();
	private final BoolSetting farm = sgRestock.bool("Farm Ender Chests").description("Out of obsidian: put down ender chests you carry and break "
		+ "them into it (8 each, with a pickaxe without Silk Touch), keeping Keep Ender Chests.").defaultValue(true)
		.visible(() -> restock.get() && block.get() == Blocks.OBSIDIAN).build();
	private final IntSetting keepChests = sgRestock.integer("Keep Ender Chests").description("How many ender chests farming leaves you.")
		.defaultValue(8).range(0, 64).visible(() -> restock.get() && farm.get() && block.get() == Blocks.OBSIDIAN).build();
	private final BoolSetting fromEnderChest = sgRestock.bool("From Ender Chest").description("From your ender chest: one you carry, put down "
		+ "beside you and picked back up with a Silk Touch pickaxe; what's missing taken out, and shulker boxes holding it (then emptied into "
		+ "your inventory).").defaultValue(true).visible(restock::get).build();

	private final SettingGroup sgBounce = settings.group("Bounce");
	private final BoolSetting bounce = sgBounce.bool("Bounce").description("Where the highway ahead is already finished for Bounce After blocks or "
		+ "more, Elytra Fly's Recast bounces you along it, stopping where building starts again. Needs an elytra: worn, or carried with "
		+ "Elytra Tweaks' No Durability.").defaultValue(true).build();
	private final IntSetting bounceAfter = sgBounce.integer("Bounce After").description("How many finished blocks ahead start a bounce.")
		.defaultValue(24).range(8, 96).visible(bounce::get).build();

	private final SettingGroup sgRender = settings.group("Render");
	private final BoolSetting showPlan = sgRender.bool("Show Plan").description("Outline what's about to be placed, what's waiting, and what's stuck.")
		.defaultValue(true).build();
	private final RenderSettings look = RenderSettings.builder(sgRender).visible(showPlan::get).build();

	/** A highway counts as beside you (Highway Snap) this far to your side. */
	private static final double SNAP_RANGE = 8;
	/** How far behind you the blueprint reaches, in blocks: what's left there as you walk on is still put right. */
	private static final double BEHIND = 3;
	/** How far ahead walking needs everything done, and the floor laid, in blocks. */
	private static final double CLEAR_AHEAD = 1.6, FLOOR_AHEAD = 2.2;
	/** How far ahead the way is aimed at while walking, pulling you onto the floor's middle. */
	private static final double STEER_AHEAD = 2.5;
	/** Ticks off the floor's height before saying so. */
	private static final int OFF_LEVEL_TICKS = 20;
	/** Ticks the job waits on a missing item before restocking (and between tries while it's still missing). */
	private static final int REMEDY_TICKS = 20;
	/** Priority of the farm's breaks against other modules'. */
	private static final int FARM_PRIORITY = 10;
	/** Ticks after farming for the obsidian on the ground to be picked up. */
	private static final int PICK_UP_TICKS = 10;
	/** Junk: ticks between throws, Filler stacks kept, and throwing starts with fewer free slots than this. */
	private static final int THROW_TICKS = 6, KEEP_FILLER_STACKS = 2, THROW_BELOW_FREE = 4;
	/** After a restock that found nothing, ticks before the next try. */
	private static final int RESTOCK_QUIET_TICKS = 600;
	/** Each highway near yours (for crossings) is looked for again this often, in ticks. */
	private static final int NEARBY_TICKS = 40;
	/**
	 * Bouncing: how far ahead of you the lane is checked while flying (past what Recast watches at a bounce's speed), and
	 * how much of it a tick; while standing, ticks between looks ahead, and before the next bounce once one's over; with
	 * no elytra to glide with, ticks before trying again.
	 */
	private static final double BOUNCE_SCAN_AHEAD = 96, BOUNCE_SCAN_STEP = 16;
	private static final int BOUNCE_LOOK_TICKS = 10, BOUNCE_AGAIN_TICKS = 40, BOUNCE_NO_ELYTRA_TICKS = 400;
	/** Highways this near you count for crossings: as far as the lane's checked ahead while bouncing, and more. */
	private static final double NEARBY_RANGE = BOUNCE_SCAN_AHEAD + 48;
	/** What the 2b2t network's other highways are as wide as, for where they cross: axis highways and rings, grid roads, diagonals. */
	private static final int AXIS_WIDTH = 4, GRID_WIDTH = 3, DIAGONAL_WIDTH = 4;

	private @Nullable Lane lane;
	/** The highway's stretch the lane follows (Highway Snap), else null. */
	private Highways.@Nullable Stretch stretch;
	/** How far along the lane its stretch ends, the way you're going; +infinity without one. */
	private double stretchEnd = Double.POSITIVE_INFINITY;
	/** Other highways' floors near you, as lanes, and how far along each runs: rails don't cross them. */
	private List<Crossing> nearby = List.of();
	private int nearbyAge;

	private @Nullable Job<Void> job;
	private Building.@Nullable Options running;
	private @Nullable String runningShape;
	/** Restocking or farming: not walked on from meanwhile. */
	private boolean busy;
	private boolean wantWalk;
	/** After farming: the obsidian on the ground walked to, else null. */
	private @Nullable Vec3 collectAt;
	private float walkYaw;
	private int offLevel, throwCooldown, restockQuiet;
	private boolean warnedOffLevel, warnedEnd, warnedNoElytra;
	/** You're pressing a movement key yourself (as of the last input). */
	private boolean userKeys;
	/**
	 * Bouncing on over a finished stretch (Elytra Fly flying the lane): the build waits meanwhile. How far along the lane
	 * it's known to be finished, the first block found that isn't (NaN until one is), whether chunks that haven't come
	 * hold the check back, and ticks before bouncing is looked at again.
	 */
	private boolean bouncing;
	private double clearTo, firstUndone = Double.NaN;
	private boolean scanHeld;
	private int bounceWait;
	private final TickCached<Map<BlockPos, Target>> plan = TickCached.of(this::computePlan);

	/** Owner of the farm's spared Silk Touch pickaxes. */
	private final Object farmSpare = new Object();

	private record Crossing(Lane lane, double from, double to) {
	}

	public HighwayBuilder() {
		super(Tags.WORLD, "Highway Builder", "Paves or digs a highway as you go along it.");
	}

	@Override
	public @Nullable String hudInfo() {
		return bouncing ? "Bouncing" : mode.get() == Mode.PAVE ? "Pave" : "Dig";
	}

	@Override
	protected void onEnable() {
		if (!inGame()) {
			disable();
			return;
		}
		if (!mc.player.onGround()) {
			error("Stand on the highway's floor to start.");
			disable();
			return;
		}
		lane = makeLane();
		nearbyAge = NEARBY_TICKS;
		offLevel = throwCooldown = restockQuiet = bounceWait = 0;
		warnedOffLevel = warnedEnd = warnedNoElytra = false;
		startJob(null);
	}

	@Override
	protected void onDisable() {
		if (bouncing) {
			bouncing = false;
			ElytraFly fly = Modules.get(ElytraFly.class);
			if (fly != null) fly.endBounce();
		}
		Job<Void> j = job;
		job = null;
		if (j != null) j.cancel();
		Myriad.inventory().spare(farmSpare, null);
		lane = null;
		stretch = null;
		nearby = List.of();
		busy = wantWalk = false;
		collectAt = null;
	}

	// ---- the lane ---------------------------------------------------------------------------------------------------

	/**
	 * The lane from where you stand: along the highway beside you (Highway Snap), else the way you face rounded to 45°,
	 * and across the floor already laid there if it's as wide as Width.
	 */
	private Lane makeLane() {
		var p = mc.player;
		// The block under your feet (standing on a full block at y 201.0, the floor is y 200).
		int floorY = Mth.floor(p.getY() - 1e-3);
		int[] step = Lane.step(p.getYRot());
		Lane l = Lane.centred(step[0], step[1], p.getX(), p.getZ(), width.get(), floorY);
		stretch = null;
		stretchEnd = Double.POSITIVE_INFINITY;
		if (highwaySnap.get() && Highways.here()) {
			Highways.Near near = Highways.near(p.getX(), p.getZ(), p.getYRot(), SNAP_RANGE);
			if (near != null) {
				int[] s = Lane.step(near.yaw());
				l = onMapLine(s[0], s[1], near.x(), near.z(), width.get(), floorY);
				stretch = near.stretch();
				Highways.Stretch st = near.stretch();
				stretchEnd = Math.max(l.along(st.x1(), st.z1()), l.along(st.x2(), st.z2()));
			}
		}
		return fitFloor(l);
	}

	/**
	 * The lane down a highway on the network's line through {@code x}, {@code z} (the middle of its blocks): an even width
	 * on an axis highway has its middle on the block edge on the line's low side, as 2b2t's are laid (the +Z highway's
	 * floor is x -2 to 1).
	 */
	static Lane onMapLine(int dx, int dz, double x, double z, int width, int floorY) {
		boolean diagonal = dx != 0 && dz != 0;
		if (!diagonal && width % 2 == 0) {
			if (dz == 0) z -= 0.5;
			else x -= 0.5;
		}
		return Lane.centred(dx, dz, x, z, width, floorY);
	}

	/**
	 * {@code l} moved across onto the floor already laid where you stand, if that floor (the run of blocks you could stand
	 * on across it, from the one nearest its middle) is as wide as {@code l}'s; else {@code l} as it is.
	 */
	private Lane fitFloor(Lane l) {
		var p = mc.player;
		double a = l.along(p.getX(), p.getZ());
		int span = l.rows() + 3;
		int mid = (int) Math.round(l.middle());
		int start = Integer.MIN_VALUE;
		for (int k = 0; k <= 2 && start == Integer.MIN_VALUE; k++) {
			if (standableRow(l, mid + k, a)) start = mid + k;
			else if (k > 0 && standableRow(l, mid - k, a)) start = mid - k;
		}
		if (start == Integer.MIN_VALUE) return l;
		int lo = start, hi = start;
		while (hi - start < span && standableRow(l, hi + 1, a)) hi++;
		while (start - lo < span && standableRow(l, lo - 1, a)) lo--;
		return hi - lo + 1 == l.rows() ? l.withRows(lo, hi) : l;
	}

	/** Whether row {@code row} has a block you could stand on at the floor's height about {@code a} blocks along. */
	private boolean standableRow(Lane l, int row, double a) {
		boolean[] found = {false};
		l.forEachCell(a - 0.75, a + 0.75, row, row, (x, z, r, s) -> {
			if (!found[0] && standable(new BlockPos(x, l.floorY(), z))) found[0] = true;
		});
		return found[0];
	}

	private boolean standable(BlockPos floor) {
		BlockState below = mc.level.getBlockState(floor);
		return !below.canBeReplaced() && !below.getCollisionShape(mc.level, floor).isEmpty()
			&& mc.level.getBlockState(floor.above()).getCollisionShape(mc.level, floor.above()).isEmpty()
			&& mc.level.getBlockState(floor.above(2)).getCollisionShape(mc.level, floor.above(2)).isEmpty();
	}

	/** The other highways of the network whose floors are near you, for where they cross yours. */
	private void findNearby() {
		if (stretch == null) {
			nearby = List.of();
			return;
		}
		var p = mc.player;
		Lane l = lane;
		List<Crossing> out = new ArrayList<>();
		for (Highways.Stretch s : Highways.STRETCHES) {
			if (s == stretch) continue;
			double len = s.length(), ux = (s.x2() - s.x1()) / len, uz = (s.z2() - s.z1()) / len;
			double along = Math.max(0, Math.min(len, (p.getX() - s.x1()) * ux + (p.getZ() - s.z1()) * uz));
			double nx = s.x1() + ux * along, nz = s.z1() + uz * along;
			if (Math.hypot(p.getX() - nx, p.getZ() - nz) > NEARBY_RANGE) continue;
			int[] step = Lane.step((float) Math.toDegrees(Math.atan2(-ux, uz)));
			int w = switch (s.highway().kind()) {
				case GRID -> GRID_WIDTH;
				case DIAGONAL, DIAMOND -> DIAGONAL_WIDTH;
				default -> AXIS_WIDTH;
			};
			Lane other = onMapLine(step[0], step[1], s.x1(), s.z1(), w, l.floorY());
			double a1 = other.along(s.x1(), s.z1()), a2 = other.along(s.x2(), s.z2());
			out.add(new Crossing(other, Math.min(a1, a2) - 1, Math.max(a1, a2) + 1));
		}
		nearby = out;
	}

	/** Whether block {@code x}, {@code z} is on another highway's floor. */
	private boolean onAnother(int x, int z) {
		for (Crossing c : nearby) {
			int r = c.lane().row(x, z);
			if (r < c.lane().lo() || r > c.lane().hi()) continue;
			double s = c.lane().along(x, z);
			if (s >= c.from() && s <= c.to()) return true;
		}
		return false;
	}

	// ---- the blueprint ----------------------------------------------------------------------------------------------

	/** The blocks around you as the highway wants them this tick. */
	private Map<BlockPos, Target> plan() {
		return plan.get();
	}

	private Map<BlockPos, Target> computePlan() {
		Map<BlockPos, Target> out = new LinkedHashMap<>();
		Lane l = lane;
		if (l == null || !inGame()) return out;
		var p = mc.player;
		double a = l.along(p.getX(), p.getZ());
		forEachTarget(a - BEHIND, a + placing.reach() + 1.5, (pos, target, s) -> out.put(pos, target));
		return out;
	}

	/** Where the plan ends, along the lane: a little past the end of the highway's stretch (+infinity without one). */
	private double planEnd() {
		return stretchEnd + lane.rows() * lane.rowStep() / 2 + 1;
	}

	/** A block of the highway and what it should be, with how far along the lane it is. */
	@FunctionalInterface
	private interface TargetConsumer {
		void accept(BlockPos pos, Target target, double along);
	}

	/**
	 * The blocks of the highway from {@code from} to {@code to} blocks along the lane (no further than {@link #planEnd}),
	 * with what each should be: the floor, the room above it and a rail each side, and what holds lava back.
	 */
	private void forEachTarget(double from, double to, TargetConsumer out) {
		Lane l = lane;
		to = Math.min(to, planEnd());
		if (to <= from) return;
		boolean pave = mode.get() == Mode.PAVE, withRails = pave && rails.get();
		int floor = l.floorY(), top = floor + height.get();
		Target fill = filler(), paving = pavement(), standOn = pave ? paving : fill;
		l.forEachCell(from, to, l.lo() - 1, l.hi() + 1, (x, z, r, s) -> {
			boolean inFloor = r >= l.lo() && r <= l.hi();
			if (inFloor || onAnother(x, z)) {
				out.accept(new BlockPos(x, floor, z), standOn, s);
				for (int y = floor + 1; y <= top; y++) out.accept(new BlockPos(x, y, z), room(new BlockPos(x, y, z), fill), s);
				seal(out, new BlockPos(x, top + 1, z), fill, s);
			} else {
				if (withRails) {
					out.accept(new BlockPos(x, floor, z), fill, s);
					out.accept(new BlockPos(x, floor + 1, z), paving, s);
				} else {
					seal(out, new BlockPos(x, floor, z), fill, s);
					seal(out, new BlockPos(x, floor + 1, z), fill, s);
				}
				for (int y = floor + 2; y <= top; y++) seal(out, new BlockPos(x, y, z), fill, s);
			}
		});
	}

	/** Room to walk: empty, but a lava (or water) source there is filled first, so it can be broken out dry. */
	private Target room(BlockPos pos, Target fill) {
		var fluid = mc.level.getFluidState(pos);
		return !fluid.isEmpty() && fluid.isSource() ? fill : Target.air();
	}

	/** Around the room: left as it is, unless it holds lava (or water), which is walled off. */
	private void seal(TargetConsumer out, BlockPos pos, Target fill, double along) {
		if (!mc.level.getFluidState(pos).isEmpty()) out.accept(pos, fill, along);
	}

	/** Block for the floor and rails (crying obsidian counts as obsidian, and stays). */
	private Target pavement() {
		Block b = block.get();
		return b == Blocks.OBSIDIAN ? Target.anyOf(Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN) : Target.anyOf(b);
	}

	/** Anything you can stand on counts; filled with Filler. */
	private Target filler() {
		Set<Block> list = filler.get();
		return new Target() {
			@Override
			public boolean matches(BlockGetter level, BlockPos pos, BlockState state) {
				return !state.canBeReplaced() && !state.getCollisionShape(level, pos).isEmpty();
			}

			@Override
			public int preference(ItemStack stack) {
				return stack.getItem() instanceof BlockItem item && list.contains(item.getBlock()) ? 0 : -1;
			}

			@Override
			public String describe() {
				return "filler";
			}
		};
	}

	// ---- the job ----------------------------------------------------------------------------------------------------

	private Building.Options options() {
		boolean turn = rotate.get();
		Placement.Options place = placing.options().withRotate(turn).withVisibleFaces(turn);
		Breaking.Options mine = breaking.options().withRange(placing.reach()).withRotate(turn).withAutoTool(true);
		return Building.Options.forServer().withPlacing(place).withBreaking(mine).withBreakWrong(true).withKeepUp(true)
			.withOrder(Building.Order.NEAREST).withPlacesPerTick(Integer.MAX_VALUE);
	}

	/** What changes the lane: a new one is worked out from where you are when one of these does. */
	private String shape() {
		return mode.get() + "/" + width.get() + "/" + highwaySnap.get();
	}

	/** Starts the build (after {@code first}, if any), restocking when it's stuck for an item. */
	private void startJob(@Nullable Step<?> first) {
		running = options();
		runningShape = shape();
		Step<Void> build = Steps.keepUp(Blueprint.dynamic(this::plan), running);
		if (restock.get()) build = build.whenStuck(Why.NO_ITEM, REMEDY_TICKS, why -> restock(why));
		Step<Void> work = first == null ? build : first.then(build);
		Job<Void> mine = job = Myriad.jobs().start(this, work.named(mode.get() == Mode.PAVE ? "Paving" : "Digging"));
		mine.result().whenComplete((v, t) -> {
			if (isEnabled() && job == mine) disable();
		});
	}

	private void restartJob(@Nullable Step<?> first) {
		Job<Void> old = job;
		job = null;
		if (old != null) old.cancel();
		startJob(first);
	}

	@Subscribe(priority = Priority.HIGH)
	private void onTick(TickEvent.Pre e) {
		if (!inGame() || lane == null) return;
		if (bouncing) {
			// Nothing else changes while Elytra Fly has you: settings changed meanwhile count once you stand.
			refreshNearby();
			tickBounce();
			return;
		}
		if (!shape().equals(runningShape)) {
			if (!mc.player.onGround()) return;
			lane = makeLane();
			nearbyAge = NEARBY_TICKS;
			restartJob(null);
		} else if (job != null && !options().equals(running)) {
			restartJob(null);
		}
		refreshNearby();
		if (restock.get() && !busy && needsPickaxe()) restartJob(restockPickaxe());
		checkLevel();
		if (restockQuiet > 0) restockQuiet--;
		throwJunk();
		boolean done = aroundDone();
		if (done && collectAt == null && bounce.get() && !userKeys && --bounceWait <= 0) {
			bounceWait = BOUNCE_LOOK_TICKS;
			if (startBounce()) return;
		}
		wantWalk = collectAt != null && mc.player.onGround() || walk.get() && done;
		if (wantWalk) {
			walkYaw = collectAt != null ? yawTo(collectAt) : steerYaw();
			Myriad.rotations().request(this, walkYaw, Float.NaN, Rotations.PRIORITY_NORMAL, Rotations.Options.MOVE_FIX, null);
		}
	}

	private void refreshNearby() {
		if (++nearbyAge < NEARBY_TICKS) return;
		nearbyAge = 0;
		findNearby();
	}

	/** Holds forward while walking on, unless you're pressing a movement key yourself. */
	@Subscribe
	private void onInput(InputEvent e) {
		userKeys = e.isMoving() || e.jump || e.sneak;
		if (!wantWalk || userKeys) return;
		e.forward = true;
		e.sprint = false;
	}

	// ---- walking ----------------------------------------------------------------------------------------------------

	/**
	 * Whether all's done around you, to walk on (with Walk) or bounce: you're on the floor (not eating, nothing open, not
	 * restocking), the stretch hasn't ended, and everything from a block or so behind you to {@link #CLEAR_AHEAD} ahead is
	 * as the highway wants it, the floor to {@link #FLOOR_AHEAD}, with no lava there.
	 */
	private boolean aroundDone() {
		Lane l = lane;
		var p = mc.player;
		// Not while the job's paused (the Jobs window) or over.
		if (busy || l == null || job == null || job.state() == Job.State.PAUSED || !job.state().isActive()) return false;
		if (!p.onGround() || p.isUsingItem() || p.isPassenger() || p.isFallFlying() || mc.gui.screen() instanceof AbstractContainerScreen<?>) return false;
		if (Mth.floor(p.getY() + 1e-3) != l.floorY() + 1) return false;
		double a = l.along(p.getX(), p.getZ());
		if (a >= stretchEnd - 0.5) {
			if (!warnedEnd) {
				warnedEnd = true;
				info("The highway's stretch ends here: face the next one and turn Highway Builder on again.");
			}
			return false;
		}
		AABB body = p.getBoundingBox().deflate(0.05, 0, 0.05);
		for (Map.Entry<BlockPos, Target> en : plan().entrySet()) {
			BlockPos pos = en.getKey();
			double s = l.along(pos.getX(), pos.getZ());
			boolean floorCell = pos.getY() == l.floorY();
			if (s < a - 1.5 || s > a + (floorCell ? FLOOR_AHEAD : CLEAR_AHEAD)) continue;
			// The block you stand on is put right once you're off it (the planner never breaks it under you).
			if (floorCell && body.intersects(pos.getX(), body.minY, pos.getZ(), pos.getX() + 1, body.maxY, pos.getZ() + 1)) continue;
			BlockState state = mc.level.getBlockState(pos);
			if (!state.getFluidState().isEmpty() || !en.getValue().matches(mc.level, pos, state)) return false;
		}
		return true;
	}

	private float yawTo(Vec3 to) {
		var p = mc.player;
		return (float) Math.toDegrees(Math.atan2(-(to.x - p.getX()), to.z - p.getZ()));
	}

	/** The way to walk: towards the floor's middle a little ahead, so you're drawn back onto it. */
	private float steerYaw() {
		Lane l = lane;
		var p = mc.player;
		double[] to = l.middlePoint(l.along(p.getX(), p.getZ()) + STEER_AHEAD);
		return (float) Math.toDegrees(Math.atan2(-(to[0] - p.getX()), to[1] - p.getZ()));
	}

	/** Says once when you've been off the floor's height a while (fallen in a hole, or up on something). */
	private void checkLevel() {
		var p = mc.player;
		boolean off = p.onGround() && Mth.floor(p.getY() + 1e-3) != lane.floorY() + 1;
		offLevel = off ? offLevel + 1 : 0;
		if (offLevel == OFF_LEVEL_TICKS && !warnedOffLevel) {
			warnedOffLevel = true;
			warn("You're off the highway's floor: walking waits until you're back on it.");
		}
		if (!off) warnedOffLevel = false;
	}

	// ---- bouncing ---------------------------------------------------------------------------------------------------

	/**
	 * Bounce: with all done around you and the next {@code Bounce After} blocks finished too (and the stretch not ending
	 * sooner), Elytra Fly bounces you down the lane while the build waits, stopping short of the first block found not done
	 * (see {@link #tickBounce}). False when it doesn't start: not enough finished ahead, Elytra Fly on already, or no
	 * elytra (said once, and tried again a while later).
	 */
	private boolean startBounce() {
		Lane l = lane;
		var p = mc.player;
		double a = l.along(p.getX(), p.getZ()), want = a + bounceAfter.get();
		if (want > stretchEnd - 0.5) return false;
		Scan ahead = scan(a, want);
		if (ahead.to() < want) return false;
		ElytraFly fly = Modules.get(ElytraFly.class);
		if (fly == null || fly.isEnabled()) return false;
		double[] middle = l.middlePoint(a);
		double origin = l.along(middle[0], middle[1]);
		clearTo = ahead.to();
		firstUndone = Double.NaN;
		scanHeld = false;
		if (!fly.bounceAlong(l.yaw(), new Vec3(middle[0], p.getY(), middle[1]), () -> bounceStop() - origin)) {
			if (!warnedNoElytra) {
				warnedNoElytra = true;
				info("Bounce: no elytra to glide with (worn, or carried with Elytra Tweaks' No Durability), so walking on.");
			}
			bounceWait = BOUNCE_NO_ELYTRA_TICKS;
			return false;
		}
		bouncing = true;
		wantWalk = false;
		if (job != null) job.pause();
		return true;
	}

	/**
	 * While Elytra Fly bounces you: the lane checked on ahead of you, until a block that isn't done is found; once you
	 * stand again (there, or short of anything else that stopped it), Elytra Fly goes off and the build goes on.
	 */
	private void tickBounce() {
		wantWalk = false;
		ElytraFly fly = Modules.get(ElytraFly.class);
		if (fly == null || fly.bounceOver()) {
			endBounce(fly);
			return;
		}
		if (!Double.isNaN(firstUndone)) return;
		var p = mc.player;
		double to = Math.min(lane.along(p.getX(), p.getZ()) + BOUNCE_SCAN_AHEAD, clearTo + BOUNCE_SCAN_STEP);
		if (to <= clearTo) return;
		Scan s = scan(clearTo, to);
		scanHeld = s.unloaded();
		if (s.to() < to && !s.unloaded()) firstUndone = s.to();
		else clearTo = s.to();
	}

	/**
	 * Where the bounce stops short of, along the lane: the first block found not done; else as far as it's known to be
	 * finished, or nowhere yet while chunks that haven't come hold the check back (Recast waits for those itself); and by
	 * the end of the highway's stretch.
	 */
	private double bounceStop() {
		double stop = !Double.isNaN(firstUndone) ? firstUndone : scanHeld ? Double.POSITIVE_INFINITY : clearTo;
		return Math.min(stop, stretchEnd - 0.5);
	}

	private void endBounce(@Nullable ElytraFly fly) {
		bouncing = false;
		if (fly != null) fly.endBounce();
		bounceWait = BOUNCE_AGAIN_TICKS;
		if (job != null && job.state() == Job.State.PAUSED) job.resume();
	}

	/**
	 * How far it's finished along the lane, from {@code from} to {@code to} at most: the first block that isn't yet as the
	 * highway wants it, or that isn't loaded ({@code unloaded} then), else {@code to}.
	 */
	private record Scan(double to, boolean unloaded) {
	}

	private Scan scan(double from, double to) {
		double[] first = {to};
		boolean[] unloaded = {false};
		forEachTarget(from, to, (pos, target, s) -> {
			if (s >= first[0]) return;
			if (!mc.level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()))) {
				first[0] = s;
				unloaded[0] = true;
				return;
			}
			BlockState state = mc.level.getBlockState(pos);
			if (!state.getFluidState().isEmpty() || !target.matches(mc.level, pos, state)) {
				first[0] = s;
				unloaded[0] = false;
			}
		});
		return new Scan(first[0], unloaded[0]);
	}

	// ---- junk ---------------------------------------------------------------------------------------------------------

	/**
	 * Throw Out Junk: with fewer than {@link #THROW_BELOW_FREE} slots free, one stack of Filler past the fullest
	 * {@link #KEEP_FILLER_STACKS}, every {@link #THROW_TICKS}, turned back along the lane for the throw (the throw goes
	 * the way the server has you looking, and you walk on the other way).
	 */
	private void throwJunk() {
		if (!throwJunk.get() || busy || lane == null || --throwCooldown > 0) return;
		if (mc.gui.screen() instanceof AbstractContainerScreen<?> || emptySlots() >= THROW_BELOW_FREE) return;
		int index = junkStack();
		if (index < 0) return;
		throwCooldown = THROW_TICKS;
		Myriad.rotations().request(this, Mth.wrapDegrees(lane.yaw() + 180), 20, Rotations.PRIORITY_HIGH, Rotations.Options.MOVE_FIX, () -> {
			ItemStack s = mc.player.getInventory().getItem(index);
			if (isFiller(s) && Myriad.inventory().safeToClick()) Myriad.inventory().drop(index, true);
		});
	}

	/** A stack of Filler past the fullest {@link #KEEP_FILLER_STACKS} (the main inventory's before the hotbar's), or -1. */
	private int junkStack() {
		List<Integer> filler = new ArrayList<>();
		for (int i = 0; i < 36; i++) if (isFiller(mc.player.getInventory().getItem(i))) filler.add(i);
		if (filler.size() <= KEEP_FILLER_STACKS) return -1;
		filler.sort((a, b) -> Integer.compare(mc.player.getInventory().getItem(b).getCount(), mc.player.getInventory().getItem(a).getCount()));
		List<Integer> extra = filler.subList(KEEP_FILLER_STACKS, filler.size());
		for (int i : extra) if (i >= 9) return i;
		return extra.getFirst();
	}

	private boolean isFiller(ItemStack s) {
		return !s.isEmpty() && s.getItem() instanceof BlockItem item && filler.get().contains(item.getBlock());
	}

	private int emptySlots() {
		int n = 0;
		for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).isEmpty()) n++;
		return n;
	}

	// ---- restocking -------------------------------------------------------------------------------------------------

	/** Whether no pickaxe is left that breaks may use (Auto Tool spares worn ones). */
	private boolean needsPickaxe() {
		return mc.player.tickCount % 20 == 0 && Myriad.inventory().findInInventory(this::usablePickaxe) < 0
			&& Myriad.inventory().findInHotbar(this::usablePickaxe) < 0 && !sources().isEmpty();
	}

	private boolean usablePickaxe(ItemStack s) {
		return s.is(ItemTags.PICKAXES) && !Myriad.inventory().isSpared(s);
	}

	private Step<Void> restockPickaxe() {
		return busy(Steps.acquire(this::usablePickaxe, 1, sources()).stuckFor(1).recover(why -> Step.supply("None found", () -> 0))
			.then(n -> Step.run(n > 0 ? "Got a pickaxe" : "No pickaxe", () -> {
				if (n == 0) warn("Out of pickaxes, and none found to restock from: breaking by hand.");
			})).named("Fetching a pickaxe"));
	}

	/** Where to restock from, in order: shulker boxes, then your ender chest. */
	private List<MaterialSource> sources() {
		List<MaterialSource> out = new ArrayList<>();
		if (fromShulkers.get()) out.add(MaterialSource.shulkerBoxes());
		if (fromEnderChest.get()) out.add(EnderChestSource.INSTANCE);
		return out;
	}

	/**
	 * Fills up with what the build is waiting for: Block (obsidian also by farming spare ender chests) or Filler. Never
	 * stuck or failed itself: what it couldn't find leaves the build waiting, and it tries again a little later.
	 */
	private Step<Void> restock(Why why) {
		return busy(Step.choose("Restock", () -> {
			if (restockQuiet > 0) return Step.nothing();
			Build b = build();
			Target missing = null;
			if (b != null) for (Build.Step st : b.steps()) {
				if (st.status() == Build.Status.NO_ITEM) {
					missing = st.target();
					break;
				}
			}
			if (missing == null) return Step.nothing();
			Target what = missing;
			Predicate<ItemStack> item = s -> what.preference(s) >= 0;
			boolean obsidian = mode.get() == Mode.PAVE && block.get() == Blocks.OBSIDIAN && what.preference(new ItemStack(Items.OBSIDIAN)) >= 0;
			ItemStack like = obsidian ? new ItemStack(Items.OBSIDIAN) : likeFor(what);
			int want = Myriad.inventory().count(item) + roomFor(like);
			BooleanSupplier isShort = () -> Myriad.inventory().count(item) < want;
			Step<Void> fetch = Step.nothing();
			if (fromShulkers.get()) fetch = fetch.then(fetchFrom(item, want, MaterialSource.shulkerBoxes()));
			if (obsidian && farm.get()) fetch = fetch.then(farmIfShort(want));
			if (fromEnderChest.get()) {
				fetch = fetch.then(Step.when(isShort, fetchFrom(item, want, EnderChestSource.INSTANCE)));
				// No obsidian in it: ender chests from it to farm.
				if (obsidian && farm.get()) fetch = fetch.then(Step.when(() -> isShort.getAsBoolean() && chests() <= keepChests.get(),
					fetchFrom(s -> s.is(Items.ENDER_CHEST), keepChests.get() + farmable(), EnderChestSource.INSTANCE).then(farmIfShort(want))));
			}
			int before = Myriad.inventory().count(item);
			String name = what.describe();
			return fetch.then(Step.run("Found?", () -> {
				if (Myriad.inventory().count(item) > before) return;
				restockQuiet = RESTOCK_QUIET_TICKS;
				warn("Out of " + name + ", and none found to restock from: trying again in 30 seconds.");
			}));
		}).named("Restocking"));
	}

	/** Up to {@code want} of {@code item} from {@code source}, never stuck or failed: what isn't there is left. */
	private static Step<Void> fetchFrom(Predicate<ItemStack> item, int want, MaterialSource source) {
		return Steps.acquire(item, want, List.of(source)).stuckFor(1).recover(w -> Step.supply("Not found", () -> 0)).then(n -> Step.nothing());
	}

	/** {@code step} with walking held off while it runs. */
	private Step<Void> busy(Step<Void> step) {
		return Step.run("Hold", () -> busy = true).then(step).finallyDo(() -> busy = false);
	}

	/** One of the items {@code target} places, for counting room: the first in your inventory it takes. */
	private ItemStack likeFor(Target target) {
		for (int i = 0; i < 36; i++) {
			ItemStack s = mc.player.getInventory().getItem(i);
			if (!s.isEmpty() && target.preference(s) >= 0) return s;
		}
		return new ItemStack(Items.NETHERRACK);
	}

	/**
	 * How many of {@code like} your inventory has room for, leaving two slots free (one for what you mine, one for a
	 * box to come back to): the room on its stacks, and a stack's worth in each other empty slot.
	 */
	private int roomFor(ItemStack like) {
		int max = like.getMaxStackSize(), room = 0, empty = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack s = mc.player.getInventory().getItem(i);
			if (s.isEmpty()) empty++;
			else if (ItemStack.isSameItemSameComponents(s, like)) room += Math.max(0, max - s.getCount());
		}
		return room + Math.max(0, empty - 2) * max;
	}

	private int chests() {
		return Myriad.inventory().count(s -> s.is(Items.ENDER_CHEST));
	}

	/** How many ender chests fit as obsidian in your inventory (8 each). */
	private int farmable() {
		return roomFor(new ItemStack(Items.OBSIDIAN)) / 8;
	}

	// ---- farming ender chests ---------------------------------------------------------------------------------------

	/** Farms spare ender chests while obsidian is short of {@code want}. */
	private Step<Void> farmIfShort(int want) {
		return Step.choose("Farm?", () -> {
			int obsidian = Myriad.inventory().count(s -> s.is(Items.OBSIDIAN));
			int chests = Math.min(chests() - keepChests.get(), Math.min(farmable(), (want - obsidian + 7) / 8));
			return obsidian >= want || chests <= 0 ? Step.nothing() : farm(chests);
		});
	}

	/**
	 * Puts ender chests down on the floor just behind you and breaks them into obsidian (8 each), as fast as the server
	 * takes them. The first is mined as usual, so the server remembers a break at that spot; from then on each tick puts
	 * one down and finishes it with a lone finish packet in the same tick (the server breaks a block where it remembers
	 * a break at once, the first one's time having passed). Nothing waits for the server's answers: one it refused or
	 * kept is put down or finished again the next tick, and with no obsidian coming for {@link #FARM_STALL_TICKS} the
	 * spot is mined afresh. Silk Touch pickaxes are left alone meanwhile (one would give the chest back). You pick the
	 * obsidian up where you stand.
	 */
	private Step<Void> farm(int chests) {
		return Step.of("Farming ender chests", () -> new Farm(chests))
			.finallyDo(() -> {
				Myriad.inventory().spare(farmSpare, null);
				collectAt = null;
			}).recover(why -> {
				warn("Couldn't farm ender chests: " + why);
				return Step.nothing();
			});
	}

	/** Picking up after farming: drops this near are walked to, for at most this many ticks. */
	private static final double COLLECT_RANGE = 4;
	private static final int COLLECT_TICKS = 60;

	/** Ticks with no obsidian coming before the spot is mined afresh; and how many times that's tried. */
	private static final int FARM_STALL_TICKS = 40, FARM_REARMS = 3;

	private final class Farm implements Step.Run<Void> {
		private final int chests;
		private @Nullable BlockPos spot;
		/** Put down since the spot was armed (the fast way). */
		private int sent;
		private boolean armed;
		private Breaking.@Nullable Attempt arming;
		private int sinceGain, rearms, pickingUp = -1, lastObsidian;

		Farm(int chests) {
			this.chests = chests;
		}

		@Override
		public void start(JobContext ctx) {
			spot = farmSpot();
			lastObsidian = obsidian();
			Myriad.inventory().spare(farmSpare, s -> s.is(ItemTags.PICKAXES) && ItemInfo.hasEnchantment(s, Enchantments.SILK_TOUCH));
		}

		@Override
		public Progress<Void> tick(JobContext ctx) {
			if (spot == null) return Progress.failed(Why.of(Why.NO_ROOM, "nowhere behind you to put an ender chest down"));
			if (pickingUp >= 0) return pickUp();
			BlockState st = mc.level.getBlockState(spot);
			boolean chest = st.is(Blocks.ENDER_CHEST);
			boolean more = sent < chests && chests() > keepChests.get() && farmable() > 0;
			int now = obsidian();
			sinceGain = now > lastObsidian ? 0 : sinceGain + 1;
			lastObsidian = now;
			if (!armed) return arm(ctx, st, chest, more);
			if (sinceGain > FARM_STALL_TICKS) {
				if (++rearms > FARM_REARMS) return Progress.failed(Why.of(Why.SERVER_REFUSED, "no obsidian coming"));
				armed = false;
				sinceGain = 0;
				return Progress.running();
			}
			if (!more) {
				// The last one finished if it's still standing, then the obsidian picked up.
				if (chest) finish();
				else pickingUp = 0;
				return Progress.running();
			}
			int chestSlot = Myriad.inventory().ensureInHotbar(s -> s.is(Items.ENDER_CHEST), -1);
			int pickSlot = Myriad.inventory().ensureInHotbar(HighwayBuilder.this::farmPickaxe, -1);
			if (chestSlot < 0 || pickSlot < 0) return Progress.stuck(Why.of(Why.NO_ITEM, chestSlot < 0 ? "ender chest" : "pickaxe without Silk Touch"));
			if (!Myriad.limits().canSend(PacketLimits.Kind.INTERACT, 1) || !Myriad.limits().canSend(PacketLimits.Kind.BLOCK_ACTION, 1)) return Progress.running();
			BlockPos s = spot;
			Vec3 point = new Vec3(s.getX() + 0.5, s.getY(), s.getZ() + 0.5);
			BlockHitResult on = new BlockHitResult(point, Direction.UP, s.below(), false);
			Runnable both = () -> {
				Myriad.inventory().silentSwap(chestSlot, () -> Packets.sendSequenced(seq -> new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, on, seq)));
				Myriad.inventory().silentSwap(pickSlot, this::finish);
				if (AntiCheat.inEffect().checksSwings()) Packets.send(ServerboundPunchPacket.INSTANCE);
			};
			// With Rotate (servers that check where you look when placing), looking at the spot first, as the
			// placement's look; a placement refused would leave the finish breaking air.
			if (rotate.get()) {
				Vec3 d = point.subtract(mc.player.getEyePosition());
				float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
				Myriad.rotations().request(HighwayBuilder.this, yaw, pitch, Rotations.PRIORITY_HIGH, Rotations.Options.MOVE_FIX, both);
			}
			else both.run();
			sent++;
			return Progress.running();
		}

		/** The first one put down and mined as usual: the server then remembers a break at the spot. */
		private Progress<Void> arm(JobContext ctx, BlockState st, boolean chest, boolean more) {
			if (arming != null) {
				if (!arming.result().isDone()) {
					if (chest) Myriad.breaking().breakBlock(ctx.job(), spot, FARM_PRIORITY, farmBreaking());
					return Progress.running();
				}
				boolean broke = arming.result().getNow(false);
				arming = null;
				if (broke) {
					armed = true;
					sinceGain = 0;
					return Progress.running();
				}
			}
			if (chest) {
				arming = Myriad.breaking().breakBlock(ctx.job(), spot, FARM_PRIORITY, farmBreaking());
				if (arming.accepted()) return Progress.running();
				Why why = Why.of(Why.BLOCKED, "can't break the ender chest: " + arming.check());
				arming = null;
				return Progress.stuck(why);
			}
			if (!more) {
				pickingUp = 0;
				return Progress.running();
			}
			if (!st.canBeReplaced()) return Progress.failed(Why.of(Why.BLOCKED, "something's where the ender chest goes"));
			int slot = Myriad.inventory().ensureInHotbar(x -> x.is(Items.ENDER_CHEST), -1);
			if (slot < 0) return Progress.stuck(Why.of(Why.NO_ITEM, "ender chest"));
			if (Myriad.placement().place(ctx.job(), spot, slot, placing.options().withRotate(rotate.get()).withVisibleFaces(rotate.get())).sent()) sent++;
			return Progress.running();
		}

		/**
		 * The obsidian on the ground: a moment for what's beside you to come in, then walked to (on the floor, within
		 * {@link #COLLECT_RANGE}) until none is left or {@link #COLLECT_TICKS} pass.
		 */
		private Progress<Void> pickUp() {
			if (++pickingUp < PICK_UP_TICKS) return Progress.running();
			ItemEntity drop = pickingUp > COLLECT_TICKS ? null : nearestDrop();
			collectAt = drop == null ? null : drop.position();
			return drop == null ? Progress.done() : Progress.running();
		}

		/** A lone finish for the chest at the spot, with the pickaxe the server now holds. */
		private void finish() {
			BlockPos s = spot;
			Packets.sendSequenced(seq -> new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, s, Direction.UP, seq));
		}
	}

	/** The nearest obsidian (or ender chest) lying on the highway's floor within {@link #COLLECT_RANGE}, or null. */
	private @Nullable ItemEntity nearestDrop() {
		Lane l = lane;
		if (l == null) return null;
		var p = mc.player;
		ItemEntity best = null;
		for (ItemEntity e : mc.level.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(COLLECT_RANGE, 1, COLLECT_RANGE))) {
			ItemStack s = e.getItem();
			if (!s.is(Items.OBSIDIAN) && !s.is(Items.ENDER_CHEST) || Math.abs(e.getY() - (l.floorY() + 1)) > 1.1) continue;
			// On the floor, or up against a rail.
			int r = l.row(Mth.floor(e.getX()), Mth.floor(e.getZ()));
			if (r < l.lo() - 1 || r > l.hi() + 1) continue;
			if (best == null || e.distanceToSqr(p) < best.distanceToSqr(p)) best = e;
		}
		return best;
	}

	private int obsidian() {
		return Myriad.inventory().count(s -> s.is(Items.OBSIDIAN));
	}

	/** A pickaxe for farming: not Silk Touch (that gives the chest back), not one Auto Tool spares. */
	private boolean farmPickaxe(ItemStack s) {
		return s.is(ItemTags.PICKAXES) && !ItemInfo.hasEnchantment(s, Enchantments.SILK_TOUCH) && !Myriad.inventory().isSpared(s);
	}

	private static Step<Void> waitTicks(String name, int ticks) {
		return Step.of(name, () -> new Step.Run<Void>() {
			private int waited;

			@Override
			public Progress<Void> tick(JobContext ctx) {
				return ++waited >= ticks ? Progress.done() : Progress.running();
			}
		});
	}

	private Breaking.Options farmBreaking() {
		return breaking.options().withRange(placing.reach()).withRotate(rotate.get()).withAutoTool(true).withPreferredEnchantment(null);
	}

	/**
	 * Where to put an ender chest down: on the floor a block behind you (or two), on the row you're in, with room and the
	 * floor under it. What it drops lands beside you.
	 */
	private @Nullable BlockPos farmSpot() {
		Lane l = lane;
		var p = mc.player;
		if (l == null) return null;
		double a = l.along(p.getX(), p.getZ());
		int row = (int) Math.round(l.rowValue(p.getX(), p.getZ()));
		for (double back : new double[]{1.2, 2.2}) {
			BlockPos[] found = {null};
			l.forEachCell(a - back - 0.75, a - back + 0.75, row, row, (x, z, r, s) -> {
				BlockPos at = new BlockPos(x, l.floorY() + 1, z);
				if (found[0] == null && mc.level.getBlockState(at).isAir() && standable(at.below())) found[0] = at;
			});
			if (found[0] != null) return found[0];
		}
		return null;
	}

	// ---- render -----------------------------------------------------------------------------------------------------

	@Subscribe(inGame = true)
	private void onRender(RenderEvent e) {
		if (showPlan.get()) BuildPlanRenderer.draw(e, build(), look);
	}

	/** The build a step of the job runs, or null. */
	private @Nullable Build build() {
		Job<Void> mine = job;
		if (mine == null) return null;
		for (Build b : Myriad.building().running()) {
			if (b.owner() instanceof Job<?> j && root(j) == mine) return b;
		}
		return null;
	}

	private static Job<?> root(Job<?> j) {
		while (j.parent() != null) j = j.parent();
		return j;
	}
}
