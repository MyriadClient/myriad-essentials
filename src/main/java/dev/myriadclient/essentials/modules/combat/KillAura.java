package dev.myriadclient.essentials.modules.combat;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.combat.TargetSettings;
import dev.myriadclient.api.combat.Targets;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.RenderEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.hook.Hook;
import dev.myriadclient.api.item.ItemInfo;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.player.Interactions;
import dev.myriadclient.api.player.Reach;
import dev.myriadclient.api.render.RenderSettings;
import dev.myriadclient.api.service.RotationSettings;
import dev.myriadclient.api.service.Rotations;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.ColorSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.setting.SavedSettings;
import dev.myriadclient.api.setting.SettingColor;
import dev.myriadclient.api.setting.SettingGroup;
import dev.myriadclient.api.util.MathUtil;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Attacks the best target in reach, the way Grim (2b2t) checks hits: it turns to face the target (walking along that
 * yaw meanwhile, so movement still matches), and hits when the look puts the target under the crosshair within your
 * entity reach, measured along the look from where you stand, as Grim does. Grim judges a hit by this tick's rotation
 * or the one before it, so a hit can go out the same tick the turn does. Hits wait for a full attack charge, go out
 * before the tick's movement as a click would, and are followed by the swing, in vanilla's order.
 * <p>
 * In Switch mode the weapon is held on the server only, as Packet Mine holds its pickaxe: your hotbar and hand stay as
 * they are (a weapon from the inventory is borrowed and put back afterwards). It's held from a few blocks before a
 * target comes into reach, so the charge, which starts over when the item in hand changes, is full by the time it does.
 * <p>
 * It pauses while you use an item (eating, blocking, drawing a bow), fly with an elytra (turning would steer you) or
 * have a container open, as vanilla can't attack then either.
 * <p>
 * For addon developers: which entity it attacks is {@link #TARGET}'s to decide (a team's priorities, a focus target),
 * from the ones its Targets settings allow in reach, best first:
 *
 * <pre>{@code
 * ctx.hook(KillAura.TARGET).named("Focus").handle(call -> focus != null && call.input().inReach().contains(focus) ? focus : call.proceed());
 * }</pre>
 */
public class KillAura extends Module {
	public enum Weapon {
		/** Only attack while holding a weapon. */
		HOLDING,
		/** Hold the best weapon on the server only, from the hotbar or the inventory, leaving your hand as it is. */
		SWITCH,
		/** Hit with whatever is in your hand. */
		ANYTHING
	}

	/** The entities a target can be chosen from: those its Targets settings allow within {@code reach}, best first. */
	public record Candidates(List<Entity> inReach, double reach) {
		public @Nullable Entity best() {
			return inReach.isEmpty() ? null : inReach.getFirst();
		}
	}

	/** Which entity Kill Aura attacks (null: none this tick). The default is the best candidate. */
	public static final Hook<Candidates, Entity> TARGET = Hook.of("myriad-essentials:kill_aura_target", "Kill Aura target",
		"Which entity in reach Kill Aura attacks.");

	private final EnumSetting<Weapon> weapon = sgGeneral.oneOf("Weapon", Weapon.HOLDING)
		.description("Holding: only attack while you hold a weapon. Switch: attack with your best weapon, from the hotbar or inventory, without changing what you hold. Anything: hit with whatever you hold.").build();
	private final RotationSettings rotation = new RotationSettings(sgGeneral);

	private final TargetSettings targets = new TargetSettings(settings, Targets.Type.PLAYERS, Targets.Type.HOSTILES);

	private final SettingGroup sgRender = settings.group("Render");
	private final BoolSetting render = sgRender.bool("Show Target").description("Outline the target.").defaultValue(true).build();
	private final ColorSetting color = sgRender.color("Color").description("The target's outline colour.").defaultValue(SettingColor.role(SettingColor.Mode.RED)).visible(render::get).build();
	private final RenderSettings look = RenderSettings.builder(sgRender).visible(render::get).throughWalls(false).build();

	/** Switch: blocks beyond reach a target may be when the weapon is taken in hand, so its charge is full on arrival. */
	private static final double PRE_CHARGE = 8;
	/** Switch: ticks the hold lasts without being renewed. */
	private static final int HOLD_TICKS = 5;

	private Entity target;

	public KillAura() {
		super(Tags.COMBAT, "Kill Aura", "Attacks targets in reach, facing them first.");
	}

	/** 2: the target's outline (Render, now Show Target, and its Color) moved into a Render group. */
	@Override
	public int settingsVersion() {
		return 2;
	}

	@Override
	protected void migrateSettings(int fromVersion, SavedSettings saved) {
		if (fromVersion == 1) {
			saved.move("General", "Render", "Render", "Show Target");
			saved.move("General", "Color", "Render", "Color");
		}
	}

	@Override
	protected void onDisable() {
		target = null;
		if (inGame()) Myriad.inventory().release(this);
	}

	@Override
	public String hudInfo() {
		return target == null ? null : target.getName().getString();
	}

	/** Before the movement packet, so the hit goes out first (like a click) and this tick's turn goes out with it. */
	@Subscribe
	private void onTick(TickEvent.Pre e) {
		target = null;
		if (!inGame()) return;
		double range = Reach.entityRange();
		Entity near = paused() ? null : targets.best(range + (weapon.get() == Weapon.SWITCH ? PRE_CHARGE : 0));
		Entity t = near == null ? null : choose(range);
		if (!armed(near != null, t != null) || t == null) return;
		target = t;

		// Aimed from where you stand: Grim measures the hit from there, from your eyes or, for one only they reach, from
		// lower ones it can't rule out (it can't tell your pose).
		Vec3 eyes = Reach.eyesFor(t, range);
		if (eyes == null) eyes = mc.player.getEyePosition();
		float[] r = MathUtil.anglesTo(eyes, aimPoint(t, eyes));
		Myriad.rotations().request(this, r[0], r[1], Rotations.PRIORITY_NORMAL, rotation.options(), null);

		// The charge counts for the item the server holds (a held weapon's, not what you see).
		if (Interactions.attackCharge() < 1) return;
		if (lands(t, range, Myriad.rotations().serverYaw(), Myriad.rotations().serverPitch()) || landsThisTick(t, range, r)) {
			Interactions.attack(t, true);
		}
	}

	/** The target within {@code range}: the best one its settings allow, unless a {@link #TARGET} hook picks another. */
	private @Nullable Entity choose(double range) {
		if (!TARGET.hooked()) return targets.best(range);
		Candidates candidates = new Candidates(targets.query().range(range).list(), range);
		Entity t = TARGET.call(this, candidates, Candidates::best);
		return t != null && t.isAlive() ? t : null;
	}

	/**
	 * Whether this tick's rotation lands, when the one asked for would: fixed for this tick's movement packet then
	 * (Grim checks a hit against it once that packet arrives).
	 */
	private boolean landsThisTick(Entity t, double range, float[] wanted) {
		if (!lands(t, range, wanted[0], wanted[1])) return false;
		float[] sent = Myriad.rotations().rotationForAction();
		return lands(t, range, sent[0], sent[1]);
	}

	/**
	 * Not with a container's screen up (you can't attack from one); a container held open with its screen closed (Remote
	 * Ender Chest's) doesn't stop it.
	 */
	private boolean paused() {
		return mc.player.isSpectator() || mc.player.isFallFlying() || mc.player.isUsingItem()
			|| mc.player.containerMenu != mc.player.inventoryMenu && mc.gui.screen() instanceof AbstractContainerScreen<?>;
	}

	/**
	 * Whether the hand is ready to fight. In Switch mode the best weapon is held on the server while a target is near
	 * ({@code near}), from a few blocks before it comes into reach; until then a module that needs the hand (Packet
	 * Mine's pickaxe) has it first.
	 */
	private boolean armed(boolean near, boolean inReach) {
		return switch (weapon.get()) {
			case ANYTHING -> near;
			case HOLDING -> near && weaponScore(Myriad.inventory().serverItem()) > 0;
			case SWITCH -> {
				if (!near) {
					Myriad.inventory().release(this);
					yield false;
				}
				int best = Myriad.inventory().bestInHotbar(this::weaponScore);
				int anywhere = Myriad.inventory().bestInInventory(this::weaponScore);
				if (anywhere >= 9) {
					// A better weapon in the inventory: borrowed into the hotbar (over a worse one if it's full), with your
					// keys released for a tick first if you're moving, as Grim requires for the click. It goes back once
					// the fight is over, and the hotbar keeps showing what was there meanwhile.
					int pulled = Myriad.inventory().borrow(this, anywhere, s -> weaponScore(s) > 0);
					if (pulled >= 0) best = pulled;
				} else if (best >= 0) {
					// Keep a borrowed weapon while fighting.
					Myriad.inventory().borrow(this, best, null);
				}
				var inv = mc.player.getInventory();
				if (best >= 0 && best != inv.getSelectedSlot() && weaponScore(inv.getItem(best)) > weaponScore(inv.getSelectedItem())) {
					if (inReach) Myriad.inventory().hold(this, best, HOLD_TICKS);
					else Myriad.inventory().holdWeakly(this, best, HOLD_TICKS);
				} else {
					Myriad.inventory().release(this);
				}
				yield true;
			}
		};
	}

	/**
	 * Whether looking along {@code yaw}/{@code pitch} meets the target's hitbox within reach from your eyes or any other
	 * height Grim measures a hit from ({@link Reach#eyeHeights()}): its Reach and Hitboxes checks take the nearest.
	 */
	private boolean lands(Entity t, double range, float yaw, float pitch) {
		AABB box = t.getBoundingBox();
		Vec3 look = MathUtil.direction(yaw, pitch).scale(range);
		for (double h : Reach.eyeHeights()) {
			Vec3 eyes = mc.player.position().add(0, h, 0);
			if (box.contains(eyes) || box.clip(eyes, eyes.add(look)).isPresent()) return true;
		}
		return false;
	}

	/**
	 * The point of the target's hitbox nearest {@code eyes}, kept well inside the box, so the look meets it at nearly the
	 * shortest reach without grazing the edge (you and the target move between the look and the hit).
	 */
	private static Vec3 aimPoint(Entity t, Vec3 eyes) {
		AABB box = t.getBoundingBox();
		double ix = box.getXsize() * 0.3, iy = Math.min(0.3, box.getYsize() * 0.3), iz = box.getZsize() * 0.3;
		return MathUtil.closestPoint(box.deflate(ix, iy, iz), eyes);
	}

	/** Damage per second at full charge (with Sharpness); 0 for things that aren't weapons or are about to break. */
	private double weaponScore(ItemStack s) {
		if (s.isEmpty() || s.isDamageableItem() && ItemInfo.durabilityFraction(s) < 0.03) return 0;
		ItemAttributeModifiers mods = s.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
		double damage = mods.compute(Attributes.ATTACK_DAMAGE, 1, EquipmentSlot.MAINHAND);
		if (damage <= 1) return 0;
		int sharpness = ItemInfo.enchantmentLevel(s, Enchantments.SHARPNESS);
		if (sharpness > 0) damage += 0.5 * sharpness + 0.5;
		return damage * mods.compute(Attributes.ATTACK_SPEED, 4, EquipmentSlot.MAINHAND);
	}

	/** The target, in the render mode. */
	@Subscribe(inGame = true)
	private void onRender(RenderEvent e) {
		if (render.get() && target != null) e.entity(target, look, color.argb());
	}
}
