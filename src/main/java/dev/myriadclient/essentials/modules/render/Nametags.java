package dev.myriadclient.essentials.modules.render;

import com.google.gson.JsonPrimitive;
import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.EntityRenderEvent;
import dev.myriadclient.api.event.events.Render2DEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.event.events.WorldEvent;
import dev.myriadclient.api.item.ItemInfo;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.render.PlayerHeads;
import dev.myriadclient.api.render.Projection;
import dev.myriadclient.api.render.WorldLabel;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.ColorSetting;
import dev.myriadclient.api.setting.DoubleSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.setting.SavedSettings;
import dev.myriadclient.api.setting.SettingColor;
import dev.myriadclient.api.setting.SettingGroup;
import dev.myriadclient.api.ui.draw.Canvas;
import dev.myriadclient.api.ui.draw.FontFamily;
import dev.myriadclient.api.util.ColorUtil;
import dev.myriadclient.api.world.Entities;
import dev.myriadclient.essentials.util.PearlOwners;
import dev.myriadclient.essentials.util.PopColors;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Readable name tags, drawn through walls:
 * <ul>
 * <li>Players: head, name, health, ping, totem pops, distance and gamemode, with their armour and held items (with
 * enchantments and durability) above.</li>
 * <li>Mobs: name and health; a crowd of one kind as one tag with a count.</li>
 * <li>Items: what's on the ground and how many, grouped when they lie together, with how long they've lain there and
 * until they despawn.</li>
 * <li>Pearls: who threw each ender pearl, remembered once the thrower has gone (PearlOwners); a heap of them by thrower.</li>
 * </ul>
 * In the theme's font or Minecraft's, on a box, with a shadow or bare. Vanilla's labels are hidden for whatever this draws.
 */
public class Nametags extends Module {
	private static final float PAD_X = 3, PAD_Y = 2, GAP = 3, ITEM = 12, ITEM_GAP = 14;
	/** Label rows for things lying together: padding round each, and the gap between rows. */
	private static final float ROW_PAD_X = 3, ROW_PAD_Y = 1.5f, ROW_GAP = 1;
	/** How near together things are grouped into one tag, blocks squared. */
	private static final double GROUP_SQR = 4;

	public enum TagFont {
		THEME, MINECRAFT
	}

	public enum Backdrop {
		BOX, SHADOW, NONE
	}

	public enum Durability {
		OFF, PERCENT, BAR
	}

	private final DoubleSetting scale = sgGeneral.decimal("Scale").description("How large the tags are.").defaultValue(1.1).range(0.3, 4).decimals(1).build();
	private final BoolSetting distanceScaling = sgGeneral.bool("Distance Scaling").description("Tags shrink a little with distance (to half size at 50 blocks). Off, they stay one size.")
		.defaultValue(true).build();
	private final DoubleSetting range = sgGeneral.decimal("Range").description("0 = no limit.").defaultValue(0).range(0, 256).decimals(0).build();
	private final EnumSetting<TagFont> font = sgGeneral.oneOf("Font", TagFont.THEME).description("Theme: the theme's font. Minecraft: its own.").build();
	private final EnumSetting<Backdrop> background = sgGeneral.oneOf("Background", Backdrop.BOX).description("Box: a tinted box behind each tag. Shadow: "
		+ "the text alone with a drop shadow. None: the text alone.").build();
	private final ColorSetting fill = sgGeneral.color("Fill").description("The box's colour.").defaultValue(0x64000000).visible(() -> background.get() == Backdrop.BOX).build();
	private final ColorSetting line = sgGeneral.color("Line").description("The outline around players' boxes (fully transparent: none).").defaultValue(SettingColor.role(SettingColor.Mode.ACCENT, 0xC0))
		.visible(() -> background.get() == Backdrop.BOX).build();

	private final SettingGroup sgPlayers = settings.group("Players");
	private final BoolSetting players = sgPlayers.bool("Players").description("Tags over players.").defaultValue(true).build();
	private final BoolSetting self = sgPlayers.bool("Self").description("Your own tag in third person.").defaultValue(true).visible(players::get).build();
	private final BoolSetting head = sgPlayers.bool("Head").description("The player's face before the name.").defaultValue(true).visible(players::get).build();
	private final BoolSetting health = sgPlayers.bool("Health").description("Health with absorption, from red to green as it fills.").defaultValue(true).visible(players::get).build();
	private final BoolSetting ping = sgPlayers.bool("Ping").description("Their ping, in milliseconds.").defaultValue(true).visible(players::get).build();
	private final BoolSetting totemPops = sgPlayers.bool("Totem Pops").description("How many totems they've popped, once they have.").defaultValue(true).visible(players::get).build();
	private final BoolSetting distance = sgPlayers.bool("Distance").description("How far away they are, in blocks.").visible(players::get).build();
	private final BoolSetting gamemode = sgPlayers.bool("Gamemode").description("[S], [C] or [SP] before the name: survival, creative or spectator.").visible(players::get).build();
	private final DoubleSetting offset = sgPlayers.decimal("Offset").description("Height above the head, in blocks.").defaultValue(0.4).range(-2, 3).decimals(1).visible(players::get).build();
	private final ColorSetting nameColor = sgPlayers.color("Name").description("The colour of names (players, mobs and pearl throwers).").defaultValue(SettingColor.role(SettingColor.Mode.TEXT)).visible(players::get).build();
	private final ColorSetting friendColor = sgPlayers.color("Friends").description("The colour of friends' names.").defaultValue(SettingColor.role(SettingColor.Mode.CYAN)).visible(players::get).build();

	private final SettingGroup sgGear = settings.group("Gear");
	private final BoolSetting armor = sgGear.bool("Armor").description("The armour they wear, above the tag.").defaultValue(true).build();
	private final BoolSetting heldItems = sgGear.bool("Held Items").description("What they hold, off hand on the left and main hand on the right.").defaultValue(true).build();
	private final BoolSetting heldItemName = sgGear.bool("Held Item Name").description("The name of what's in their main hand, above their gear.").defaultValue(true).visible(heldItems::get).build();
	private final EnumSetting<Durability> durability = sgGear.oneOf("Durability", Durability.OFF).description("Under each piece: none, the percentage left, or a bar.").build();
	private final BoolSetting enchants = sgGear.bool("Enchantments").description("Short enchantment names over each item. None where the server hides "
		+ "them (2b2t sends Protection I alone for any enchanted item).").build();
	private final ColorSetting useProgress = sgGear.color("Use Progress").description("Bar over the item being eaten or used.").defaultValue(0x5000C800).visible(heldItems::get).build();

	private final SettingGroup sgOthers = settings.group("Others");
	private final BoolSetting mobs = sgOthers.bool("Mobs").description("Name and health over mobs.").build();
	private final BoolSetting items = sgOthers.bool("Items").description("Names and counts over dropped items.").defaultValue(true).build();
	private final BoolSetting itemFrames = sgOthers.bool("Item Frames").description("The item in each item frame, over the frame (empty frames "
		+ "get none).").build();
	private final BoolSetting group = sgOthers.bool("Group").description("One tag for things together: items by kind, mobs by type, pearls by thrower, "
		+ "framed items by kind, each with a count.").defaultValue(true).build();
	private final BoolSetting itemIcons = sgOthers.bool("Item Icons").description("Each item's icon before its name.").defaultValue(true)
		.visible(() -> items.get() || itemFrames.get()).build();
	private final BoolSetting despawnTimer = sgOthers.bool("Despawn Timer").description("How long until an item despawns: exact for items you saw dropped, "
		+ "at most (≤) for one already lying there when you came, which the server doesn't say the age of.").visible(items::get).build();
	private final BoolSetting itemAge = sgOthers.bool("Item Age").description("How long an item has lain there: exact for items you saw dropped, at least "
		+ "(≥) since you first saw it for others.").visible(items::get).build();
	private final DoubleSetting itemRange = sgOthers.decimal("Item Range").description("How near items (and item frames) have to be for a tag, in blocks.")
		.defaultValue(32).range(1, 128).decimals(0).visible(() -> items.get() || itemFrames.get()).build();
	private final BoolSetting pearls = sgOthers.bool("Pearls").description("Who threw each ender pearl.").defaultValue(true).build();

	/** Vanilla's: how many ticks an item lies on the ground. */
	private static final int ITEM_LIFETIME = 6000;
	/**
	 * First seen this young and moving faster than a tick of gravity, an item has just been dropped, and its age here
	 * is its age.
	 */
	private static final int ITEM_JUST_DROPPED_TICKS = 10;
	private static final double ITEM_MOVING_SQR = 0.0036;
	/**
	 * The game time each item was dropped at, when it was seen dropped; else the time it was first seen, negated and
	 * less one (so its age is only known to be at least that much).
	 */
	private final Map<ItemEntity, Long> droppedAt = new WeakHashMap<>();
	/** Rows a group shows at most, the last saying how many more kinds there are. */
	private static final int MAX_ROWS = 8;

	private record Segment(String text, int color) {
	}

	/** A label row's part: text, or an item's icon. */
	private record Part(String text, int color, @Nullable ItemStack item) {
		static Part text(String text, int color) {
			return new Part(text, color, null);
		}

		static Part icon(ItemStack stack) {
			return new Part("", 0, stack);
		}
	}

	public Nametags() {
		super(Tags.RENDER, "Nametags", "Draws readable name tags for players, mobs, items, item frames and pearls.");
	}

	/** 2: Background and Durability became choices (box, shadow or none; percent or bar), Group Items became Group. */
	@Override
	public int settingsVersion() {
		return 2;
	}

	@Override
	protected void migrateSettings(int fromVersion, SavedSettings saved) {
		if (fromVersion > 1) return;
		saved.map("General", "Background", v -> v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean()
			? new JsonPrimitive(v.getAsBoolean() ? "BOX" : "SHADOW") : v);
		saved.map("Gear", "Durability", v -> v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean()
			? new JsonPrimitive(v.getAsBoolean() ? "PERCENT" : "OFF") : v);
		saved.rename("Others", "Group Items", "Group");
	}

	/** Vanilla's tag stays off whatever this module draws its own for. */
	@Subscribe
	private void onVanillaTag(EntityRenderEvent.Nametag e) {
		Entity entity = e.entity();
		boolean ours = entity instanceof Player ? players.get() : entity instanceof ItemEntity ? items.get() : entity instanceof ItemFrame ? itemFrames.get()
			: entity instanceof LivingEntity && !(entity instanceof ArmorStand) && mobs.get();
		if (ours) e.cancel();
	}

	@Subscribe(inGame = true)
	private void onRender(Render2DEvent e) {
		Canvas c = e.canvas();
		Vec3 cam = Projection.camera();
		List<Player> shownPlayers = new ArrayList<>();
		List<LivingEntity> shownMobs = new ArrayList<>();
		List<ThrownEnderpearl> shownPearls = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!entity.isAlive() || (range.get() > 0 && entity.distanceToSqr(cam) > range.get() * range.get())) continue;
			if (entity instanceof Player p) {
				if (players.get() && (p != mc.player || (self.get() && !mc.options.getCameraType().isFirstPerson()))) shownPlayers.add(p);
			} else if (entity instanceof ThrownEnderpearl pearl) {
				if (pearls.get() && PearlOwners.owner(pearl) != null) shownPearls.add(pearl);
			} else if (entity instanceof LivingEntity mob && !(entity instanceof ArmorStand) && mobs.get()) {
				shownMobs.add(mob);
			}
		}
		// Far tags first so near ones draw on top.
		List<Runnable> draws = new ArrayList<>();
		List<Double> depth = new ArrayList<>();
		for (Player p : shownPlayers) {
			draws.add(() -> drawPlayer(c, p, e.tickDelta()));
			depth.add(p.distanceToSqr(cam));
		}
		for (List<LivingEntity> g : groups(shownMobs)) {
			draws.add(() -> drawMobs(c, g, e.tickDelta()));
			depth.add(g.getFirst().distanceToSqr(cam));
		}
		for (List<ThrownEnderpearl> g : groups(shownPearls)) {
			draws.add(() -> drawPearls(c, g, e.tickDelta()));
			depth.add(g.getFirst().distanceToSqr(cam));
		}
		Integer[] order = new Integer[draws.size()];
		for (int i = 0; i < order.length; i++) order[i] = i;
		java.util.Arrays.sort(order, Comparator.comparingDouble(i -> -depth.get(i)));
		for (int i : order) draws.get(i).run();
		if (items.get()) drawItems(c, e.tickDelta());
		if (itemFrames.get()) drawFrames(c, e.tickDelta());
	}

	/** Things within {@link #GROUP_SQR} of a group's first one, together (each alone without Group). */
	private <T extends Entity> List<List<T>> groups(List<T> all) {
		List<List<T>> groups = new ArrayList<>();
		for (T t : all) {
			List<T> target = null;
			if (group.get()) {
				for (List<T> g : groups) {
					if (g.getFirst().distanceToSqr(t) < GROUP_SQR) {
						target = g;
						break;
					}
				}
			}
			if (target == null) groups.add(target = new ArrayList<>());
			target.add(t);
		}
		return groups;
	}

	// ---- text, in the theme's font or Minecraft's --------------------------------------------------------------------

	/** Minecraft's font scaled to the theme font's height at {@code size}. */
	private float mcScale(Canvas c, float size) {
		return c.textHeight(FontFamily.SANS, size) / (mc.font.lineHeight - 1);
	}

	private float textWidth(Canvas c, float size, String text) {
		return font.get() == TagFont.MINECRAFT ? mc.font.width(text) * mcScale(c, size) : c.textWidth(FontFamily.SANS, size, text);
	}

	private float textHeight(Canvas c, float size) {
		return c.textHeight(FontFamily.SANS, size);
	}

	/**
	 * Draws {@code text} at ({@code x}, {@code y}) with the shadow the background wants; returns its width. Minecraft's
	 * font goes through vanilla's text, above what the canvas drew so far (see {@link #flushForText}).
	 */
	private float text(Canvas c, float size, String text, float x, float y, int color) {
		boolean shadow = background.get() != Backdrop.NONE;
		if (font.get() == TagFont.MINECRAFT) {
			float s = mcScale(c, size);
			var ctx = c.drawContext();
			ctx.pose().pushMatrix();
			ctx.pose().translate(x, y);
			ctx.pose().scale(s, s);
			ctx.text(mc.font, Component.literal(text), 0, 0, color, shadow);
			ctx.pose().popMatrix();
			return mc.font.width(text) * s;
		}
		if (shadow) c.text(FontFamily.SANS, size, text, x + 0.6f, y + 0.6f, 0x99000000);
		return c.text(FontFamily.SANS, size, text, x, y, color);
	}

	/** With Minecraft's font, what the canvas drew (boxes, icons) goes first, so the text lands on it. */
	private void flushForText(Canvas c) {
		if (font.get() == TagFont.MINECRAFT) c.flush();
	}

	private float tagScale(Vec3 at) {
		return scale.getFloat() * (distanceScaling.get() ? WorldLabel.distanceScale(at) : 1);
	}

	private void box(Canvas c, float x, float y, float w, float h, int outline) {
		if (background.get() != Backdrop.BOX) return;
		float r = Math.min(Myriad.ui().theme().rounding.get(), h / 2);
		c.roundRect(x, y, w, h, r, fill.argb());
		if ((outline >>> 24) != 0) c.outline(x, y, w, h, r, 1, outline);
	}

	/**
	 * One row of a label, centred on {@code at} on screen and {@code lift} above it; returns its height, or -1 when
	 * {@code at} is behind you or far off screen.
	 */
	private float row(Canvas c, Vec3 at, float lift, List<Part> parts) {
		Vec3 s = Projection.toScreen(at);
		if (s == null || !Projection.onScreen(s, 200)) return -1;
		float k = tagScale(at) * 0.9f;
		float size = c.defaultFontSize() * k, th = textHeight(c, size), icon = th * 1.25f;
		float width = 0;
		boolean hasIcon = false;
		for (int i = 0; i < parts.size(); i++) {
			Part p = parts.get(i);
			hasIcon |= p.item != null;
			width += (p.item != null ? icon : textWidth(c, size, p.text)) + (i > 0 ? GAP * k : 0);
		}
		float w = width + ROW_PAD_X * 2 * k, h = (hasIcon ? icon : th) + ROW_PAD_Y * 2 * k;
		float x = (float) s.x - w / 2, y = (float) s.y - h - lift;
		box(c, x, y, w, h, 0);
		float cx = x + ROW_PAD_X * k, ty = y + ROW_PAD_Y * k + (hasIcon ? (icon - th) / 2 : 0);
		List<Runnable> texts = new ArrayList<>();
		for (Part p : parts) {
			if (p.item != null) {
				c.item(p.item, cx, y + ROW_PAD_Y * k, icon, true);
				cx += icon + GAP * k;
				continue;
			}
			float tx = cx;
			texts.add(() -> text(c, size, p.text, tx, ty, p.color));
			cx += textWidth(c, size, p.text) + GAP * k;
		}
		flushForText(c);
		texts.forEach(Runnable::run);
		return h;
	}

	/** Rows stacked up from {@code at}, the first lowest, as many as fit {@link #MAX_ROWS}. */
	private void rows(Canvas c, Vec3 at, List<List<Part>> rows) {
		float lift = 0;
		for (List<Part> r : rows) {
			float h = row(c, at, lift, r);
			if (h < 0) return;
			lift += h + ROW_GAP;
		}
	}

	// ---- players ----------------------------------------------------------------------------------------------------

	private void drawPlayer(Canvas c, Player p, float tickDelta) {
		AABB box = Entities.lerpedBox(p, tickDelta);
		Vec3 at = new Vec3(box.getCenter().x, box.maxY + offset.get(), box.getCenter().z);
		Vec3 s = Projection.toScreen(at);
		if (s == null || !Projection.onScreen(s, 100)) return;
		float k = tagScale(at);
		float size = c.defaultFontSize() * k;
		float th = textHeight(c, size);

		List<Segment> segs = segments(p);
		float width = 0;
		for (int i = 0; i < segs.size(); i++) width += textWidth(c, size, segs.get(i).text) + (i > 0 ? GAP * k : 0);
		boolean face = head.get() && p instanceof AbstractClientPlayer;
		if (face) width += th + GAP * k;
		float w = width + PAD_X * 2 * k, h = th + PAD_Y * 2 * k;
		float x = (float) s.x - w / 2, y = (float) s.y - h;
		box(c, x, y, w, h, line.argb());
		float cx = x + PAD_X * k, ty = y + PAD_Y * k;
		int nameIndex = gamemode.get() ? 1 : 0;
		List<Runnable> texts = new ArrayList<>();
		for (int i = 0; i < segs.size(); i++) {
			if (i == nameIndex && face) {
				PlayerHeads.draw(c, p, cx, ty, th);
				cx += th + GAP * k;
			}
			Segment seg = segs.get(i);
			float tx = cx;
			texts.add(() -> text(c, size, seg.text, tx, ty, seg.color));
			cx += textWidth(c, size, seg.text) + GAP * k;
		}
		flushForText(c);
		texts.forEach(Runnable::run);
		if (armor.get() || heldItems.get()) drawGear(c, p, (float) s.x, y - 1, k, size);
	}

	/** The optional gamemode, the name, then the stats. */
	private List<Segment> segments(Player p) {
		List<Segment> segs = new ArrayList<>();
		PlayerInfo entry = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(p.getUUID());
		if (gamemode.get()) segs.add(new Segment(p.isCreative() ? "[C]" : p.isSpectator() ? "[SP]" : "[S]", 0xFFAAAAAA));
		segs.add(new Segment(p.getGameProfile().name(), Entities.isFriend(p) ? friendColor.argb() : nameColor.argb()));
		if (health.get()) segs.add(healthSegment(p));
		if (ping.get()) segs.add(new Segment((entry == null ? 0 : entry.getLatency()) + "ms", 0xFFCCCCCC));
		if (distance.get() && p != mc.player) segs.add(new Segment(String.format(Locale.ROOT, "%.0fm", mc.player.distanceTo(p)), 0xFFCCCCCC));
		if (totemPops.get()) {
			int pops = Myriad.server().totemPops(p);
			if (pops > 0) segs.add(new Segment("-" + pops, PopColors.of(pops)));
		}
		return segs;
	}

	private static Segment healthSegment(LivingEntity e) {
		float hp = e.getHealth() + e.getAbsorptionAmount();
		return new Segment(String.format(Locale.ROOT, "%.1f", hp), ColorUtil.lerp(0xFFFF5555, 0xFF55FF55, Math.clamp(hp / e.getMaxHealth(), 0f, 1f)));
	}

	/**
	 * The gear row above the tag: each piece's enchantments stacked tight above it, its durability as a thin bar or a
	 * small percentage just under it, and the main hand's name over the tallest column.
	 */
	private void drawGear(Canvas c, Player p, float centerX, float bottom, float k, float textSize) {
		List<ItemStack> stacks = new ArrayList<>(6);
		if (heldItems.get()) stacks.add(p.getOffhandItem());
		if (armor.get()) {
			stacks.add(p.getItemBySlot(EquipmentSlot.HEAD));
			stacks.add(p.getItemBySlot(EquipmentSlot.CHEST));
			stacks.add(p.getItemBySlot(EquipmentSlot.LEGS));
			stacks.add(p.getItemBySlot(EquipmentSlot.FEET));
		}
		if (heldItems.get()) stacks.add(p.getMainHandItem());
		if (stacks.stream().allMatch(ItemStack::isEmpty)) return;

		float item = ITEM * k;
		// Lines a little tighter than the text's height in the theme's font; Minecraft's fills its height, so a full line.
		float small = textSize * 0.55f, smallH = textHeight(c, small), enchantStep = smallH * (font.get() == TagFont.MINECRAFT ? 1.05f : 0.85f);
		// Columns as wide as the widest label in them needs, so neighbours' enchantments and percentages never run together.
		float widest = 0;
		for (ItemStack st : stacks) {
			if (st.isEmpty()) continue;
			if (enchants.get()) for (String ench : enchantNames(st)) widest = Math.max(widest, textWidth(c, small, ench));
			if (durability.get() == Durability.PERCENT && st.isDamageableItem()) widest = Math.max(widest, textWidth(c, small, "100%"));
		}
		float step = Math.max(ITEM_GAP * k, widest + 2 * k);
		float under = switch (durability.get()) {
			case OFF -> 0;
			case PERCENT -> smallH;
			case BAR -> Math.max(1.5f, 1.5f * k) + 1;
		};
		float x0 = centerX - stacks.size() * step / 2, y = bottom - item - under;
		float top = y;
		List<Runnable> texts = new ArrayList<>();
		for (int i = 0; i < stacks.size(); i++) {
			ItemStack st = stacks.get(i);
			if (st.isEmpty()) continue;
			float ix = x0 + i * step + (step - item) / 2;
			boolean main = heldItems.get() && i == stacks.size() - 1, off = heldItems.get() && i == 0;
			if (p.isUsingItem() && ((main && p.getUsedItemHand() == InteractionHand.MAIN_HAND) || (off && p.getUsedItemHand() == InteractionHand.OFF_HAND))) {
				int max = p.getUseItem().getUseDuration(p);
				float prog = max <= 0 ? 0 : Math.clamp((max - p.getUseItemRemainingTicks()) / (float) max, 0f, 1f);
				c.rect(ix, y, item * prog, item, useProgress.argb());
			}
			c.item(st, ix, y, item);
			if (st.isDamageableItem()) {
				float pct = ItemInfo.durabilityFraction(st);
				int color = ColorUtil.lerp(0xFFFF5555, 0xFF55FF55, pct);
				if (durability.get() == Durability.BAR) {
					float bh = Math.max(1.5f, 1.5f * k), bw = item * 0.85f, bx = ix + (item - bw) / 2;
					c.rect(bx, y + item + 1, bw, bh, 0xB0000000);
					c.rect(bx, y + item + 1, bw * pct, bh, color);
				} else if (durability.get() == Durability.PERCENT) {
					String t = Math.round(pct * 100) + "%";
					float tx = ix + (item - textWidth(c, small, t)) / 2;
					texts.add(() -> text(c, small, t, tx, y + item, color));
				}
			}
			if (enchants.get()) {
				float ey = y;
				for (String ench : enchantNames(st)) {
					ey -= enchantStep;
					float tx = ix + (item - textWidth(c, small, ench)) / 2, ty = ey;
					texts.add(() -> text(c, small, ench, tx, ty, 0xFFD8A8FF));
				}
				top = Math.min(top, ey);
			}
		}
		if (heldItems.get() && heldItemName.get() && !p.getMainHandItem().isEmpty()) {
			String name = p.getMainHandItem().getHoverName().getString();
			float ts = textSize * 0.7f;
			float tx = centerX - textWidth(c, ts, name) / 2, ty = top - textHeight(c, ts) - 0.5f;
			texts.add(() -> text(c, ts, name, tx, ty, 0xFFFFFFFF));
		}
		flushForText(c);
		texts.forEach(Runnable::run);
	}

	/**
	 * Short names for the item's first four enchantments: a one-word one's first three letters ("Pro", "Unb"), a
	 * longer one's initials ("FP" Fire Protection, "FF" Feather Falling), with the level past I ("Pro4"). Protection I and
	 * nothing else is how a server that hides enchantments marks an enchanted item (Paper's item obfuscation: 2b2t): none.
	 */
	static List<String> enchantNames(ItemStack stack) {
		var all = stack.getEnchantments().entrySet();
		if (all.size() == 1) {
			Object2IntMap.Entry<Holder<Enchantment>> only = all.iterator().next();
			if (only.getIntValue() == 1 && only.getKey().is(Enchantments.PROTECTION)) return List.of();
		}
		List<String> out = new ArrayList<>();
		for (Object2IntMap.Entry<Holder<Enchantment>> e : all) {
			if (out.size() == 4) break;
			String path = e.getKey().unwrapKey().map(k -> k.identifier().getPath()).orElse("?");
			out.add(shortName(path) + (e.getIntValue() > 1 ? e.getIntValue() : ""));
		}
		return out;
	}

	static String shortName(String path) {
		String[] words = path.split("_");
		if (words.length == 1) {
			String w = path.length() <= 3 ? path : path.substring(0, 3);
			return w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1);
		}
		StringBuilder b = new StringBuilder();
		for (String w : words) if (!w.isEmpty() && !w.equals("of") && !w.equals("the")) b.append(Character.toUpperCase(w.charAt(0)));
		return b.toString();
	}

	// ---- mobs, pearls and items -------------------------------------------------------------------------------------

	/** One mob: name and health. A crowd: a row per kind, most first, with how many. */
	private void drawMobs(Canvas c, List<LivingEntity> mobs, float tickDelta) {
		Vec3 at = top(mobs, tickDelta, 0.3);
		if (mobs.size() == 1) {
			LivingEntity mob = mobs.getFirst();
			Segment hp = healthSegment(mob);
			row(c, at, 0, List.of(Part.text(mob.getName().getString(), nameColor.argb()), Part.text(hp.text, hp.color)));
			return;
		}
		rows(c, at, countedRows(mobs, m -> m.getName().getString(), name -> nameColor.argb(), null));
	}

	/** Pearls by thrower, as last known once they've gone (PearlOwners). */
	private void drawPearls(Canvas c, List<ThrownEnderpearl> pearls, float tickDelta) {
		rows(c, top(pearls, tickDelta, 0.25), countedRows(pearls, PearlOwners::owner,
			owner -> Myriad.friends().isFriend(owner) ? friendColor.argb() : nameColor.argb(), null));
	}

	/** The middle of a group's tops, {@code above} higher. */
	private static Vec3 top(List<? extends Entity> group, float tickDelta, double above) {
		double x = 0, y = 0, z = 0;
		for (Entity en : group) {
			AABB box = Entities.lerpedBox(en, tickDelta);
			x += box.getCenter().x;
			y += box.maxY;
			z += box.getCenter().z;
		}
		int n = group.size();
		return new Vec3(x / n, y / n + above, z / n);
	}

	/**
	 * A row per key ({@code key} of each), most first, as "key xN", the last of {@link #MAX_ROWS} saying how many more
	 * kinds there are; {@code icon}, when given, puts each key's icon first.
	 */
	private <T> List<List<Part>> countedRows(List<T> all, Function<T, String> key, Function<String, Integer> color,
											 @Nullable Function<String, ItemStack> icon) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (T t : all) {
			String k = key.apply(t);
			if (k != null) counts.merge(k, 1, Integer::sum);
		}
		List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
		sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
		List<List<Part>> rows = new ArrayList<>();
		for (int i = 0; i < sorted.size() && i < MAX_ROWS; i++) {
			if (i == MAX_ROWS - 1 && sorted.size() > MAX_ROWS) {
				rows.add(List.of(Part.text("+" + (sorted.size() - i) + " more", nameColor.argb())));
				break;
			}
			Map.Entry<String, Integer> en = sorted.get(i);
			String text = en.getValue() > 1 ? en.getKey() + " x" + en.getValue() : en.getKey();
			rows.add(icon != null ? List.of(Part.icon(icon.apply(en.getKey())), Part.text(text, color.apply(en.getKey())))
				: List.of(Part.text(text, color.apply(en.getKey()))));
		}
		return rows;
	}

	/** Every pearl in sight noted with its owner, not only those near enough to be labelled (see PearlOwners). */
	@Subscribe(inGame = true)
	private void onTick(TickEvent.Post e) {
		if (!pearls.get() || mc.player.tickCount % 10 != 0) return;
		for (Entity entity : mc.level.entitiesForRendering()) if (entity instanceof ThrownEnderpearl pearl) PearlOwners.owner(pearl);
	}

	@Subscribe
	private void onLeave(WorldEvent.Leave e) {
		PearlOwners.save();
	}

	@Override
	protected void onDisable() {
		PearlOwners.save();
	}

	private void drawItems(Canvas c, float tickDelta) {
		double maxSq = itemRange.get() * itemRange.get();
		List<ItemEntity> near = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof ItemEntity item && mc.player.distanceToSqr(entity) <= maxSq) near.add(item);
		}
		for (List<ItemEntity> g : groups(near)) {
			// One row per kind of item, its icon first, most first; stacked on screen just above the pile, a row apart
			// (spaced in the world, a big pile's column stood blocks tall, far from what it named).
			Map<String, Integer> counts = new LinkedHashMap<>();
			Map<String, ItemStack> icons = new LinkedHashMap<>();
			Map<String, Long> oldest = new LinkedHashMap<>();
			for (ItemEntity it : g) {
				String name = it.getItem().getHoverName().getString();
				counts.merge(name, it.getItem().getCount(), Integer::sum);
				// The row's oldest item: the first to despawn. Unknown ages (negative) only bound it.
				oldest.merge(name, droppedAt(it), Nametags::older);
				icons.putIfAbsent(name, it.getItem().copyWithCount(1));
			}
			List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
			sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
			List<List<Part>> rows = new ArrayList<>();
			for (int i = 0; i < sorted.size() && i < MAX_ROWS; i++) {
				if (i == MAX_ROWS - 1 && sorted.size() > MAX_ROWS) {
					rows.add(List.of(Part.text("+" + (sorted.size() - i) + " more", nameColor.argb())));
					break;
				}
				Map.Entry<String, Integer> en = sorted.get(i);
				String text = en.getValue() > 1 ? en.getKey() + " x" + en.getValue() : en.getKey();
				long dropped = oldest.get(en.getKey());
				List<Part> parts = new ArrayList<>(4);
				if (itemIcons.get()) parts.add(Part.icon(icons.get(en.getKey())));
				parts.add(Part.text(text, nameColor.argb()));
				if (itemAge.get()) parts.add(Part.text(age(dropped), 0xFFAAAAAA));
				if (despawnTimer.get()) parts.add(Part.text(despawn(dropped), 0xFFFFCC66));
				rows.add(parts);
			}
			rows(c, top(g, tickDelta, 0.3), rows);
		}
	}

	/** Over item frames, what each holds: one row per kind in a group (a map wall's maps), with how many frames hold it. */
	private void drawFrames(Canvas c, float tickDelta) {
		double maxSq = itemRange.get() * itemRange.get();
		List<ItemFrame> near = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof ItemFrame frame && !frame.getItem().isEmpty() && mc.player.distanceToSqr(entity) <= maxSq) near.add(frame);
		}
		for (List<ItemFrame> g : groups(near)) {
			Map<String, Integer> counts = new LinkedHashMap<>();
			Map<String, ItemStack> icons = new LinkedHashMap<>();
			for (ItemFrame frame : g) {
				ItemStack s = frame.getItem();
				String name = s.getHoverName().getString();
				counts.merge(name, s.getCount(), Integer::sum);
				icons.putIfAbsent(name, s.copyWithCount(1));
			}
			List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
			sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
			List<List<Part>> rows = new ArrayList<>();
			for (int i = 0; i < sorted.size() && i < MAX_ROWS; i++) {
				if (i == MAX_ROWS - 1 && sorted.size() > MAX_ROWS) {
					rows.add(List.of(Part.text("+" + (sorted.size() - i) + " more", nameColor.argb())));
					break;
				}
				Map.Entry<String, Integer> en = sorted.get(i);
				List<Part> parts = new ArrayList<>(2);
				if (itemIcons.get()) parts.add(Part.icon(icons.get(en.getKey())));
				parts.add(Part.text(en.getValue() > 1 ? en.getKey() + " x" + en.getValue() : en.getKey(), nameColor.argb()));
				rows.add(parts);
			}
			rows(c, top(g, tickDelta, 0.1), rows);
		}
	}

	/** The game time {@code item} was dropped at, or (unknown) minus one less the time it was first seen. */
	private long droppedAt(ItemEntity item) {
		return droppedAt.computeIfAbsent(item, it -> it.getAge() <= ITEM_JUST_DROPPED_TICKS && it.getDeltaMovement().lengthSqr() > ITEM_MOVING_SQR
			? mc.level.getGameTime() - it.getAge() : -1 - mc.level.getGameTime());
	}

	/** Of two drop times ({@link #droppedAt}), the one that despawns first; an unknown one bounds it at its first sight. */
	private static long older(long a, long b) {
		long ta = a >= 0 ? a : -1 - a, tb = b >= 0 ? b : -1 - b;
		if (ta != tb) return ta < tb ? a : b;
		return a < 0 ? a : b;
	}

	private String age(long dropped) {
		long now = mc.level.getGameTime();
		return dropped >= 0 ? clock(now - dropped) : "≥" + clock(now - (-1 - dropped));
	}

	private String despawn(long dropped) {
		long now = mc.level.getGameTime();
		return dropped >= 0 ? clock(dropped + ITEM_LIFETIME - now) : "≤" + clock(-1 - dropped + ITEM_LIFETIME - now);
	}

	/** {@code ticks} as minutes and seconds. */
	private static String clock(long ticks) {
		long seconds = Math.max(0, ticks) / 20;
		return seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60;
	}
}
