package dev.myriadclient.essentials.modules.render;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.EntityEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.event.events.WorldEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.DoubleSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.setting.RegistryListSetting;
import dev.myriadclient.api.setting.SettingGroup;
import dev.myriadclient.api.util.Format;
import dev.myriadclient.api.util.Texts;
import dev.myriadclient.api.world.Entities;
import dev.myriadclient.api.world.FakePlayers;
import dev.myriadclient.essentials.util.PearlOwners;
import dev.myriadclient.essentials.util.PopColors;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Chat lines about what happens around you, from what the server sends anyway (nothing is sent):
 * <ul>
 * <li>Totem pops: each other player's pops so far on one line that updates as they pop, and how many they'd popped
 * when they die (core's count, {@code EntityEvent.TotemPopped} and {@code Died}). Yours are Offhand's to tell.</li>
 * <li>Visual range: what comes into your client's view and leaves it, players on one line each that updates, other
 * kinds on a line of their own with where they were.</li>
 * <li>Pearls: where an ender pearl landed, whose it was (PearlOwners) and how far from you.</li>
 * </ul>
 */
public class Notifier extends Module {
	/** Chat line ids, one per player's pops and per player's view line: ids are global, so they start with the mod id. */
	private static final String ID = "myriad-essentials:notifier/";
	/** Ticks ahead a removed pearl is followed to see whether it was about to hit something. */
	private static final int LANDING_TICKS = 3;
	/** How near a removed pearl has to be to a block or entity to count as against it, in blocks. */
	private static final double TOUCHING = 0.1;

	public enum RangeEvent {
		ENTER, LEAVE, BOTH
	}

	private final SettingGroup sgPops = settings.group("Totem Pops");
	private final BoolSetting pops = sgPops.bool("Totem Pops").description("Count other players' totem pops in chat, a line each that updates, and say how many "
		+ "they'd popped when they die.").defaultValue(true).build();
	private final BoolSetting popsIgnoreFriends = sgPops.bool("Ignore Friends").description("Not for friends.").visible(pops::get).build();
	private final DoubleSetting popsRange = sgPops.decimal("Range").description("Only pops this near are said, in blocks; further ones still count toward "
		+ "the total (0 = any distance).").defaultValue(0).range(0, 256).decimals(0).visible(pops::get).build();

	private final SettingGroup sgRange = settings.group("Visual Range");
	private final BoolSetting visualRange = sgRange.bool("Visual Range").description("Say when something comes into your view or leaves it.").defaultValue(true)
		.onChanged(v -> {
			listen();
			seedView();
		}).build();
	private final EnumSetting<RangeEvent> rangeEvent = sgRange.oneOf("Event", RangeEvent.BOTH).description("When it comes into view, when it leaves, or both.")
		.visible(visualRange::get).build();
	private final RegistryListSetting<EntityType<?>> entities = sgRange.entityTypes("Entities").description("What to watch for.").defaultValue(EntityTypes.PLAYER)
		.visible(visualRange::get).build();
	private final BoolSetting rangeIgnoreFriends = sgRange.bool("Ignore Friends").description("Not for friends.").visible(visualRange::get).build();
	private final BoolSetting ignoreFakePlayers = sgRange.bool("Ignore Fake Players").description("Not for the dummies .fakeplayer spawns.").defaultValue(true)
		.visible(visualRange::get).build();
	private final BoolSetting sound = sgRange.bool("Sound").description("A sound only you hear: high as something comes into view, low as it leaves.")
		.visible(visualRange::get).build();

	private final SettingGroup sgPearls = settings.group("Pearls");
	private final BoolSetting pearls = sgPearls.bool("Pearls").description("Say where an ender pearl landed, whose it was and how far from you.").defaultValue(true)
		.onChanged(v -> listen()).build();
	private final BoolSetting pearlsIgnoreOwn = sgPearls.bool("Ignore Own").description("Not your own pearls.").defaultValue(true).visible(pearls::get).build();
	private final BoolSetting pearlsIgnoreFriends = sgPearls.bool("Ignore Friends").description("Not friends' pearls.").visible(pearls::get).build();

	/**
	 * Entities joining and leaving the world are only posted while something listens, and that's every entity (items,
	 * arrows, experience orbs): listened to only while Visual Range or Pearls is on.
	 */
	private final EntityListener entityListener = new EntityListener();

	/** Each player's current pops line, while they have one since they last died. */
	private final Map<UUID, String> popLines = new HashMap<>();
	private long nextPopLine;

	/** What's counted as in view (by UUID): only these are said to leave it. */
	private final Set<UUID> inView = new HashSet<>();
	/** The level {@link #inView} is for: a dimension change swaps the level without removing its entities one by one. */
	private @Nullable Level viewLevel;
	/**
	 * Added and removed this tick, looked at once it's over: a fake player is only known to be one after it's added,
	 * a player who respawns in view is removed and added again at once, and a pearl's landing is judged with the
	 * blocks the server changed in the same tick (a trapdoor closed on a stasis chamber) in place.
	 */
	private final List<Entity> added = new ArrayList<>(), removed = new ArrayList<>();

	public Notifier() {
		super(Tags.RENDER, "Notifier", "Says in chat when players pop totems, what comes into view or leaves it, and where pearls land.");
	}

	@Override
	protected void onEnable() {
		listen();
		seedView();
	}

	@Override
	protected void onDisable() {
		listen();
		clear();
		PearlOwners.save();
	}

	@Subscribe
	private void onLeave(WorldEvent.Leave e) {
		clear();
		PearlOwners.save();
	}

	private void clear() {
		popLines.clear();
		inView.clear();
		viewLevel = null;
		added.clear();
		removed.clear();
	}

	private void listen() {
		boolean on = isEnabled() && (visualRange.get() || pearls.get());
		var bus = Myriad.events();
		if (on && !bus.isSubscribed(entityListener)) bus.subscribe(entityListener);
		else if (!on && bus.isSubscribed(entityListener)) bus.unsubscribe(entityListener);
		if (!on) {
			added.clear();
			removed.clear();
		}
	}

	private final class EntityListener {
		@Subscribe
		private void onAdded(EntityEvent.Added e) {
			// Noted while the thrower is still loaded to say whose it is: they may be gone by the time it lands.
			if (pearls.get() && e.entity() instanceof ThrownEnderpearl pearl) PearlOwners.owner(pearl);
			if (visualRange.get()) added.add(e.entity());
		}

		@Subscribe
		private void onRemoved(EntityEvent.Removed e) {
			Entity entity = e.entity();
			if (visualRange.get() || pearls.get() && entity instanceof ThrownEnderpearl) removed.add(entity);
		}
	}

	@Subscribe(inGame = true)
	private void onTick(TickEvent.Post e) {
		if (mc.level != viewLevel) {
			// A new world or dimension: what was in view went with the old level.
			inView.clear();
			viewLevel = mc.level;
			added.removeIf(en -> en.level() != mc.level);
			removed.removeIf(en -> en.level() != mc.level);
		}
		if (added.isEmpty() && removed.isEmpty()) return;
		List<Entity> in = List.copyOf(added), out = List.copyOf(removed);
		added.clear();
		removed.clear();
		if (pearls.get()) for (Entity en : out) if (en instanceof ThrownEnderpearl pearl) pearlGone(pearl);
		if (visualRange.get()) viewChanged(in, out);
	}

	// ---- totem pops -------------------------------------------------------------------------------------------------

	@Subscribe(inGame = true)
	private void onPop(EntityEvent.TotemPopped e) {
		if (!pops.get() || !(e.entity() instanceof Player p) || !popsFor(p) || !inPopRange(p)) return;
		String id = popLines.computeIfAbsent(p.getUUID(), u -> ID + "pops/" + u + "/" + nextPopLine++);
		Myriad.chat(name(p).append(gray(" popped ")).append(count(e.pops(), "totem", "totems")), id);
	}

	@Subscribe(inGame = true)
	private void onDeath(EntityEvent.Died e) {
		if (!pops.get() || !(e.entity() instanceof Player p) || !popsFor(p)) return;
		// Their line for this life is finished: the next pop starts another, so this one stays in chat.
		String id = popLines.remove(p.getUUID());
		if (e.pops() == 0 || id == null && !inPopRange(p)) return;
		Component line = name(p).append(gray(" died after ")).append(count(e.pops(), "pop", "pops"));
		if (id != null) Myriad.chat(line, id);
		else Myriad.chat(line);
	}

	private boolean popsFor(Player p) {
		return p != mc.player && !(popsIgnoreFriends.get() && Entities.isFriend(p));
	}

	private boolean inPopRange(Player p) {
		double r = popsRange.get();
		return r <= 0 || mc.player.distanceToSqr(p) <= r * r;
	}

	// ---- visual range -----------------------------------------------------------------------------------------------

	/**
	 * What's already in view when Visual Range starts is counted as in view without a word, so it's said when it
	 * leaves.
	 */
	private void seedView() {
		inView.clear();
		viewLevel = mc.level;
		if (!isEnabled() || !visualRange.get() || mc.level == null) return;
		for (Entity en : mc.level.entitiesForRendering()) if (en != mc.player && watched(en)) inView.add(en.getUUID());
	}

	private boolean watched(Entity en) {
		return entities.contains(en.getType()) && !(rangeIgnoreFriends.get() && Entities.isFriend(en)) && !(ignoreFakePlayers.get() && FakePlayers.isFake(en));
	}

	private void viewChanged(List<Entity> in, List<Entity> out) {
		Map<UUID, Entity> gone = new HashMap<>();
		for (Entity en : out) gone.put(en.getUUID(), en);
		boolean entered = false, left = false;
		for (Entity en : in) {
			UUID id = en.getUUID();
			// Removed and added again in the same tick (a player respawning in view): still in view.
			if (gone.remove(id) != null && inView.contains(id)) continue;
			if (en.isRemoved() || en == mc.player || en.level() != mc.level || !watched(en) || !inView.add(id)) continue;
			if (rangeEvent.get() != RangeEvent.LEAVE) {
				announce(en, true);
				entered = true;
			}
		}
		for (Entity en : gone.values()) {
			if (!inView.remove(en.getUUID()) || rangeEvent.get() == RangeEvent.ENTER || !entities.contains(en.getType())) continue;
			announce(en, false);
			left = true;
		}
		// One sound each way a tick, however many came or went.
		if (sound.get() && entered) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 2f));
		if (sound.get() && left) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1f));
	}

	/** A player's line is theirs, updated as they come and go; anything else gets a line each time, with where it was. */
	private void announce(Entity en, boolean entered) {
		MutableComponent line = name(en).append(gray(entered ? " entered your view" : " left your view"));
		if (en instanceof Player) {
			Myriad.chat(line, ID + "view/" + en.getUUID());
			return;
		}
		Myriad.chat(line.append(gray(" at ")).append(Texts.coords(en.blockPosition())));
	}

	// ---- pearls -----------------------------------------------------------------------------------------------------

	/** A pearl left the world: said if it had landed, not if it only went out of view or vanished with its thrower. */
	private void pearlGone(ThrownEnderpearl pearl) {
		String owner = PearlOwners.owner(pearl);
		boolean own = pearl.getOwner() == mc.player || owner != null && owner.equalsIgnoreCase(mc.player.getGameProfile().name());
		if (own && pearlsIgnoreOwn.get() || owner != null && pearlsIgnoreFriends.get() && Myriad.friends().isFriend(owner)) return;
		Vec3 at = landedAt(pearl);
		if (at == null) return;
		MutableComponent who = owner == null ? gray("A pearl") : name(owner).append(gray("'s pearl"));
		Myriad.chat(who.append(gray(" landed at ")).append(Texts.coords(BlockPos.containing(at)))
			.append(gray(", " + Format.distance(mc.player.position().distanceTo(at)) + " from you")));
	}

	/**
	 * Where {@code pearl}, just removed by the server, landed; null if it hadn't. The removal doesn't say: every one the
	 * server makes reaches the client as DISCARDED, whether the pearl landed, flew out of view or vanished with its
	 * thrower. But the client flies pearls itself, so one that landed is against a block or an entity, or a tick or two
	 * from one; one in open air went out of view. Its spot is where it was before the hit, where the thrower is put.
	 */
	private static @Nullable Vec3 landedAt(ThrownEnderpearl pearl) {
		Level level = pearl.level();
		// Already against something: its flight here got there first, or a trapdoor closed on it in a stasis chamber.
		if (!level.noCollision(pearl, pearl.getBoundingBox().inflate(TOUCHING))) return pearl.position();
		Entity owner = pearl.getOwner();
		Vec3 pos = pearl.position(), motion = pearl.getDeltaMovement();
		AABB box = pearl.getBoundingBox();
		for (int i = 0; i < LANDING_TICKS; i++) {
			// As a pearl moves itself: gravity, then drag.
			motion = motion.add(0, -pearl.getGravity(), 0).scale(pearl.isInWater() ? 0.8 : 0.99);
			Vec3 next = pos.add(motion);
			if (level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, pearl)).getType() != HitResult.Type.MISS) return pos;
			AABB sweep = box.move(pos.subtract(pearl.position())).expandTowards(motion).inflate(1);
			if (ProjectileUtil.getEntityHitResult(level, pearl, pos, next, sweep, en -> en != owner && en.canBeHitByProjectile(),
				ProjectileUtil.DEFAULT_ENTITY_HIT_RESULT_MARGIN) != null) return pos;
			pos = next;
		}
		return null;
	}

	// ---- text -------------------------------------------------------------------------------------------------------

	private static MutableComponent name(Entity en) {
		return en instanceof Player p ? name(p.getGameProfile().name()) : Component.literal(en.getName().getString()).withStyle(ChatFormatting.WHITE);
	}

	/** A player's name, friends in aqua. */
	private static MutableComponent name(String player) {
		return Component.literal(player).withStyle(Myriad.friends().isFriend(player) ? ChatFormatting.AQUA : ChatFormatting.WHITE);
	}

	private static MutableComponent gray(String text) {
		return Component.literal(text).withStyle(ChatFormatting.GRAY);
	}

	/** "1 totem", "4 totems", the number in the pop colours. */
	private static MutableComponent count(int n, String one, String many) {
		return Texts.colored(String.valueOf(n), PopColors.of(n)).append(gray(" " + (n == 1 ? one : many)));
	}
}
