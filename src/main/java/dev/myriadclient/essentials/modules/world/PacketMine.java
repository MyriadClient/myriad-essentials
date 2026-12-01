package dev.myriadclient.essentials.modules.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.BlockBreakEvent;
import dev.myriadclient.api.event.events.PacketEvent;
import dev.myriadclient.api.event.events.RenderEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Modules;
import dev.myriadclient.essentials.modules.automation.AutoTool;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.player.Interactions;
import dev.myriadclient.api.player.Reach;
import dev.myriadclient.api.render.HighlightStyle;
import dev.myriadclient.api.render.RenderLook;
import dev.myriadclient.api.render.RenderSettings;
import dev.myriadclient.api.service.Breaking;
import dev.myriadclient.api.service.BreakingSettings;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.ColorSetting;
import dev.myriadclient.api.setting.SavedSettings;
import dev.myriadclient.api.setting.SettingColor;
import dev.myriadclient.api.setting.SettingGroup;
import dev.myriadclient.api.util.ColorUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * Hit a block once and it's mined for you with packets, through the shared breaking service, while your hand stays
 * free: with {@link AutoTool} on, the best tool is swapped in only to start and finish (brought into the hotbar from
 * your inventory when you stand still), Silk Touch for blocks that break at once or that no tool mines faster (glass);
 * with it off, what you hold. Any block your crosshair reaches can be picked, measured as the server does, to the block's nearest
 * point; one you walk out of reach of is dropped. A mined block stays on screen until the server says it's gone, so a
 * finish it refuses never shows the block gone while the server still has it. Hold the button and drag to line up
 * every block you pass over; your hand swings while you hold, and not otherwise (the swing Grim expects with each break
 * packet is sent unseen). Timed for Grim (2b2t): vanilla's full break time from the start, judged by the tool you start
 * with, and vanilla's pause between blocks, so finishes aren't refused. The block you mined last can be re-broken with a
 * single packet when something is placed back there, once enough time has passed for that block.
 * <p>
 * Mode Fast is the decoy trick for older Grim builds (see {@code Breaking.Mode.FAST_GRIM}; current Grim catches it):
 * blocks finish at 70% of the time, with decoy start packets that kept older Grim from noticing, and Double Break mines
 * a second block meanwhile.
 */
public class PacketMine extends Module {
	private final BreakingSettings breaking = new BreakingSettings(sgGeneral);
	private final BoolSetting queue = sgGeneral.bool("Queue").description("A new click adds to the line, instead of replacing the blocks still waiting. "
		+ "Dragging while you hold always adds.").build();
	private final BoolSetting autoRebreak = sgGeneral.bool("Auto Rebreak").description("Break the last mined block again as soon as something placed there can be.").build();
	private final BoolSetting rotate = sgGeneral.bool("Rotate").description("Face the block when starting and finishing, for servers that check.").build();

	/** Opacities the block being mined fades between by default: faint as it starts, filled in as it breaks. */
	private static final int START_ALPHA = 38, END_ALPHA = 166;
	/** Opacities of the queue and the block Auto Rebreak watches by default. */
	private static final int QUEUE_ALPHA = 110, REBREAK_ALPHA = 140;
	/** The block Auto Rebreak watches: just outlined. */
	private static final RenderLook REBREAK_LOOK = RenderLook.of(HighlightStyle.OUTLINE);
	private static final double RENDER_INFLATE = 0.004;

	private final SettingGroup sgRender = settings.group("Render");
	private final ColorSetting startColor = sgRender.color("Start Color").description("The block being mined as it starts breaking; its opacity fades the whole look (fill, outline and glow).")
		.defaultValue(SettingColor.role(SettingColor.Mode.ACCENT, START_ALPHA)).build();
	private final ColorSetting endColor = sgRender.color("End Color").description("The block being mined once it's broken, until the server says it's gone; "
		+ "the colour and opacity blend from Start as it breaks.").defaultValue(SettingColor.role(SettingColor.Mode.ACCENT, END_ALPHA)).build();
	private final ColorSetting queueColor = sgRender.color("Queue Color").description("Blocks waiting their turn, in the Queue look; its opacity fades the whole look.")
		.defaultValue(SettingColor.role(SettingColor.Mode.ACCENT, QUEUE_ALPHA)).build();
	private final ColorSetting rebreakColor = sgRender.color("Rebreak Color").description("The block Auto Rebreak watches, outlined; its opacity fades the whole look.")
		.defaultValue(SettingColor.role(SettingColor.Mode.ACCENT, REBREAK_ALPHA)).visible(autoRebreak::get).build();
	/** The block being mined: by default no outline, just a fill that thickens as it breaks (see {@link #onRender}). */
	private final RenderSettings miningLook = RenderSettings.builder(sgRender)
		.defaults(HighlightStyle.OUTLINE.withOutlineWidth(0).withFill(HighlightStyle.Fill.SOLID).withFillOpacity(1)).lineWidth(0).build();
	/** Blocks waiting their turn: by default a thin outline, no fill, so they don't compete with the block being mined. */
	private final RenderSettings queueLook = RenderSettings.builder(sgRender).named("Queue")
		.defaults(HighlightStyle.OUTLINE.withOutlineWidth(1).withFill(HighlightStyle.Fill.NONE)).lineWidth(1).build();

	/** Positions this module asked to break that haven't finished. */
	private final List<BlockPos> mining = new ArrayList<>();
	private BlockPos last;
	/** The player's tick a swing last went to the server in. */
	private int swungTick = -1;

	public PacketMine() {
		super(Tags.WORLD, "Packet Mine", "Mines the blocks you hit for you, with your hand free.");
	}

	/**
	 * 2: the Fast switch became the standard breaking Mode. 3: the block being mined got its own Start and End colours.
	 * 4: the queue and the block Auto Rebreak watches got groups of their own, in place of General's Color. 5: the colours
	 * and the mined block's look moved into one Render group; the queue's and the rebreak block's looks are fixed. 6: the
	 * mined block's look is one for both render modes (the Render window).
	 */
	@Override
	public int settingsVersion() {
		return 6;
	}

	@Override
	protected void migrateSettings(int fromVersion, SavedSettings saved) {
		if (fromVersion == 1) {
			saved.move("General", "Fast", "General", "Mode");
			saved.map("General", "Mode", v -> v.getAsBoolean() ? new JsonPrimitive("FAST") : null);
		}
		if (fromVersion == 2) {
			// The mined block was Color, faded from 15% to 65% of its opacity: a chosen Color carries over to both ends.
			saved.get("General", "Color").ifPresent(c -> {
				saved.set("Mining", "Start Color", withAlpha(c, a -> Math.round(a * START_ALPHA / 255f)));
				saved.set("Mining", "End Color", withAlpha(c, a -> Math.round(a * END_ALPHA / 255f)));
			});
		}
		if (fromVersion == 3) {
			// Color drew the queue at a fixed 110 and the rebreak block at 140, whatever its own opacity.
			saved.get("General", "Color").ifPresent(c -> {
				saved.set("Queue", "Color", withAlpha(c, a -> QUEUE_ALPHA));
				saved.set("Auto Rebreak", "Color", withAlpha(c, a -> REBREAK_ALPHA));
			});
			saved.remove("General", "Color");
		}
		if (fromVersion == 4) {
			saved.renameGroup("Mining", "Render");
			saved.move("Queue", "Color", "Render", "Queue Color");
			saved.move("Auto Rebreak", "Color", "Render", "Rebreak Color");
			saved.json().remove("queue");
			saved.json().remove("auto_rebreak");
		}
		if (fromVersion == 5) RenderSettings.migrate(saved, "Render", null);
	}

	/**
	 * A saved colour ({@code {"color": "#AARRGGBB", "mode": ...}}, or just the hex) with its opacity changed by
	 * {@code alpha}.
	 */
	private static JsonElement withAlpha(JsonElement saved, IntUnaryOperator alpha) {
		JsonObject o = saved.isJsonObject() ? saved.getAsJsonObject().deepCopy() : new JsonObject();
		if (!saved.isJsonObject()) {
			o.addProperty("color", saved.getAsString());
			o.addProperty("mode", SettingColor.Mode.STATIC.name());
		}
		int c = ColorUtil.parseHex(o.get("color").getAsString());
		o.addProperty("color", ColorUtil.toHex(ColorUtil.withAlpha(c, alpha.applyAsInt(ColorUtil.alpha(c)))));
		return o;
	}

	@Override
	protected void onDisable() {
		mining.clear();
		last = null;
	}

	@Override
	public String hudInfo() {
		return mining.isEmpty() ? null : String.valueOf(mining.size());
	}

	/** A click: a new selection (replacing what's waiting, unless Queue is on). Vanilla swings for the click. */
	@Subscribe
	private void onStart(BlockBreakEvent.Start e) {
		if (!inGame() || mc.player.isCreative()) return;
		e.cancel();
		select(e.pos(), !queue.get());
	}

	/**
	 * Holding the button: vanilla would keep mining the block under the crosshair; instead every block it passes over
	 * joins the line, and the hand swings as long as you hold.
	 */
	@Subscribe
	private void onProgress(BlockBreakEvent.Progress e) {
		if (!inGame() || mc.player.isCreative()) return;
		e.cancel();
		select(e.pos(), false);
		// The hand swings on screen every tick you hold; the server only needs one swing a tick, and vanilla's for the
		// click (or the breaking service's with a start) may have gone already.
		if (swungTick == mc.player.tickCount) mc.player.swing(InteractionHand.MAIN_HAND, mc.player.getMainHandItem().getAttackAnimation(), false);
		else Interactions.swing(InteractionHand.MAIN_HAND);
	}

	@Subscribe(packets = ServerboundPunchPacket.class)
	private void onSend(PacketEvent.Send e) {
		if (mc.player != null) swungTick = mc.player.tickCount;
	}

	private void select(BlockPos pos, boolean replaceWaiting) {
		if (mining.contains(pos)) return;
		if (replaceWaiting) {
			// Drop what's still waiting its turn; blocks already being mined carry on.
			for (BlockPos p : new ArrayList<>(mining)) {
				if (Myriad.breaking().progress(p) == 0) {
					Myriad.breaking().cancel(p);
					mining.remove(p);
				}
			}
		}
		Breaking.Attempt a = Myriad.breaking().breakBlock(this, pos, 0, options());
		if (!a.accepted()) return;
		BlockPos key = a.pos();
		mining.add(key);
		a.result().thenAccept(broken -> {
			mining.remove(key);
			if (broken) last = key;
		});
	}

	private Breaking.Options options() {
		// No swings of its own: your hand only moves while you hold the button.
		// The block stays on screen until the server says it's gone: a refused finish never shows it gone.
		// The tool is Auto Tool's to pick: with it off, blocks are mined with what you hold.
		return breaking.options().withRotate(rotate.get()).withSwing(false).withRange(Reach.blockRange()).withWaitForServer(true)
			.withAutoTool(Modules.isActive(AutoTool.class)).withPreferredEnchantment(AutoTool.preferredEnchantment());
	}

	@Subscribe(inGame = true)
	private void onTick(TickEvent.Post e) {
		mining.removeIf(p -> !Myriad.breaking().isPending(p));
		if (autoRebreak.get() && last != null && Myriad.breaking().canRebreak(last)) select(last, false);
	}

	/**
	 * The queue in its own look (an outline unless changed); the block being mined in the Render look,
	 * blending from Start to End Color as it breaks and staying at End until the server says it's gone; and the block
	 * Auto Rebreak watches, outlined.
	 */
	@Subscribe(inGame = true)
	private void onRender(RenderEvent e) {
		for (BlockPos pos : mining) {
			float progress = Myriad.breaking().progress(pos);
			if (progress == 0) e.box(renderBox(pos), queueLook, queueColor.argb());
			else e.box(renderBox(pos), miningLook, ColorUtil.lerp(startColor.argb(), endColor.argb(), progress));
		}
		if (autoRebreak.get() && last != null && !mining.contains(last)) e.box(renderBox(last), REBREAK_LOOK, rebreakColor.argb());
	}

	/** The block's outline, a hair larger: exactly on an ESP's box of the same block, the two flicker through each other. */
	private AABB renderBox(BlockPos pos) {
		VoxelShape shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
		return (shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos)).inflate(RENDER_INFLATE);
	}
}
