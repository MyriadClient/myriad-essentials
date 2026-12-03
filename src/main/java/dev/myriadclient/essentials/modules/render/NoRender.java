package dev.myriadclient.essentials.modules.render;

import com.google.gson.JsonPrimitive;
import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.BlockRenderEvent;
import dev.myriadclient.api.event.events.EntityRenderEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Modules;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.setting.RegistryListSetting;
import dev.myriadclient.api.setting.SavedSettings;
import dev.myriadclient.api.setting.SettingGroup;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Set;
import java.util.function.Function;

/** Hides distracting overlays, HUD parts, entities and blocks. Read by this addon's render mixins. */
public class NoRender extends Module {
	/** Where fog starts with Fog hidden: never reached. Start and end must differ, or the fog shader divides by zero. */
	public static final float FOG_FAR = 1_000_000f;

	/** What happens to boss bars. */
	public enum BossBars {
		SHOW, STACK, HIDE
	}

	private final SettingGroup sgOverlays = settings.group("Overlays");
	public final BoolSetting hurtCam = sgGeneral.bool("Hurt Camera").description("No camera shake when you take damage.").defaultValue(true).build();
	public final BoolSetting totem = sgGeneral.bool("Totem Animation").description("No totem pop animation.").defaultValue(true).build();
	public final BoolSetting weather = sgGeneral.bool("Weather").description("No rain or snow.").build();
	public final BoolSetting toasts = sgGeneral.bool("Toasts").description("No advancement, recipe or system toasts.").build();
	public final BoolSetting fire = sgOverlays.bool("Fire Overlay").description("No flames across the screen while you burn.").defaultValue(true).build();
	public final BoolSetting blockOverlay = sgOverlays.bool("Block Overlay").description("No texture when your head is inside a block.").defaultValue(true).build();
	public final BoolSetting liquidOverlay = sgOverlays.bool("Liquid Overlay").description("No underwater texture.").build();
	public final BoolSetting vignette = sgOverlays.bool("Vignette").description("No darkened screen edges.").defaultValue(true).build();
	public final BoolSetting portal = sgOverlays.bool("Portal Overlay").description("No purple swirl or screen warp while you stand in a portal.").defaultValue(true).build();
	public final BoolSetting pumpkin = sgOverlays.bool("Pumpkin Overlay").description("See normally while wearing a carved pumpkin.").defaultValue(true).build();
	public final BoolSetting powderSnow = sgOverlays.bool("Powder Snow Overlay").description("No frost around the screen while freezing.").defaultValue(true).build();
	public final BoolSetting spyglass = sgOverlays.bool("Spyglass Overlay").description("Zoom with a spyglass without the black ring.").build();

	private final SettingGroup sgEffects = settings.group("Effects");
	public final BoolSetting blindness = sgEffects.bool("Blindness").description("See normally while blinded.").defaultValue(true).build();
	public final BoolSetting darkness = sgEffects.bool("Darkness").description("No pulsing darkness near wardens and sculk shriekers.").defaultValue(true).build();
	public final BoolSetting nausea = sgEffects.bool("Nausea").description("No screen warping from nausea.").defaultValue(true).build();
	public final BoolSetting ownEffectParticles = sgEffects.bool("Your Effect Particles").description("No potion swirls from your own effects; they drift right in front of the camera.")
		.defaultValue(true).build();

	private final SettingGroup sgHud = settings.group("HUD");
	private final EnumSetting<BossBars> bossBar = sgHud.oneOf("Boss Bar", BossBars.SHOW).description("The boss health bars at the top of the screen. "
		+ "Stack: ones that look the same drawn once with a count (Wither x2), at the lowest health among them. Hide: none.").build();
	public final BoolSetting statusEffects = sgHud.bool("Status Effects").description("No potion icons in the top right.").build();
	public final BoolSetting xpBar = sgHud.bool("XP Bar").description("No experience bar or level above the hotbar.").build();
	public final BoolSetting itemName = sgHud.bool("Item Name").description("No item name above the hotbar when switching.").build();
	public final BoolSetting scoreboard = sgHud.bool("Scoreboard").description("No scoreboard on the right of the screen.").build();

	private final SettingGroup sgWorld = settings.group("World");
	public final BoolSetting armor = sgWorld.bool("Armor").description("No armour on players and mobs.").build();
	public final BoolSetting burning = sgWorld.bool("Burning").description("No flames on burning entities.").build();
	public final BoolSetting damageTint = sgWorld.bool("Damage Tint").description("No red tint on hurt entities.").build();
	public final BoolSetting fog = sgWorld.bool("Fog").description("No distance or weather fog (water and lava fog stay).").build();
	public final BoolSetting glint = sgWorld.bool("Enchantment Glint").description("No shimmer on enchanted items and armour.").build();
	public final BoolSetting deadEntities = sgWorld.bool("Dead Entities").description("Hide entities as soon as they die.").onChanged(v -> updateFilters()).build();
	private final RegistryListSetting<EntityType<?>> entities = sgWorld.entityTypes("Entities").description("Entity types never drawn.").onChanged(v -> updateFilters()).build();
	private final RegistryListSetting<Block> blocks = sgWorld.blocks("Blocks").description("Blocks never drawn.").onChanged(v -> {
		updateFilters();
		reload();
	}).build();
	public final BoolSetting vines = sgWorld.bool("Vines").description("Hide vines, kelp and other hanging plants.").onChanged(v -> {
		updateFilters();
		reload();
	}).build();
	public final BoolSetting textureRotations = sgWorld.bool("Texture Rotations").description("The same texture turn on every block (stone, dirt...) and no random offsets (flowers, grass): both can leak coordinates.")
		.onChanged(v -> reload()).build();

	public NoRender() {
		super(Tags.RENDER, "No Render", "Hides distracting effects, overlays and things.");
	}

	/** 2: Boss Bar became a choice (show, stack or hide); hidden became Hide. */
	@Override
	public int settingsVersion() {
		return 2;
	}

	@Override
	protected void migrateSettings(int fromVersion, SavedSettings saved) {
		if (fromVersion > 1) return;
		saved.map("HUD", "Boss Bar", v -> v.isJsonPrimitive() && v.getAsJsonPrimitive().isBoolean()
			? new JsonPrimitive(v.getAsBoolean() ? "HIDE" : "SHOW") : v);
	}

	/** What happens to boss bars: Show while No Render is off. Read by BossHealthOverlayMixin. */
	public static BossBars bossBars() {
		NoRender m = Modules.active(NoRender.class);
		return m == null ? BossBars.SHOW : m.bossBar.get();
	}

	/**
	 * Whether No Render is on and hides the thing {@code option} picks, e.g. {@code NoRender.hides(n -> n.fire)}.
	 * Used by this addon's mixins.
	 */
	public static boolean hides(Function<NoRender, BoolSetting> option) {
		NoRender m = Modules.active(NoRender.class);
		return m != null && option.apply(m).get();
	}

	/**
	 * The entity and block filters only listen while they have something to hide: the block one is asked for every block
	 * of every chunk the game meshes, and the entity one for every entity each frame, so an idle listener there is
	 * tens of thousands of calls a second for nothing.
	 */
	private final EntityFilter entityFilter = new EntityFilter();
	private final BlockFilter blockFilter = new BlockFilter();

	private final class EntityFilter {
		@Subscribe
		private void onEntity(EntityRenderEvent.Visible e) {
			Entity entity = e.entity();
			if (entities.contains(entity.getType()) || deadEntities.get() && entity instanceof LivingEntity l && l.isDeadOrDying()) e.cancel();
		}
	}

	private final class BlockFilter {
		/** Hidden blocks leave the chunk mesh (asked on the chunk builder threads; settings are safe to read there). */
		@Subscribe
		private void onBlock(BlockRenderEvent e) {
			Block b = e.state().getBlock();
			if (blocks.contains(b) || vines.get() && VINES.contains(b)) e.cancel();
		}
	}

	private static final Set<Block> VINES = Set.of(Blocks.VINE, Blocks.CAVE_VINES, Blocks.CAVE_VINES_PLANT, Blocks.TWISTING_VINES, Blocks.TWISTING_VINES_PLANT,
		Blocks.WEEPING_VINES, Blocks.WEEPING_VINES_PLANT, Blocks.KELP, Blocks.KELP_PLANT, Blocks.GLOW_LICHEN);

	@Override
	protected void onEnable() {
		updateFilters();
		reload();
	}

	@Override
	protected void onDisable() {
		updateFilters();
		reload();
	}

	private void updateFilters() {
		listen(entityFilter, isEnabled() && (!entities.get().isEmpty() || deadEntities.get()));
		listen(blockFilter, isEnabled() && (!blocks.get().isEmpty() || vines.get()));
	}

	private static void listen(Object listener, boolean on) {
		var bus = Myriad.events();
		if (on && !bus.isSubscribed(listener)) bus.subscribe(listener);
		else if (!on && bus.isSubscribed(listener)) bus.unsubscribe(listener);
	}

	private void reload() {
		if (isEnabled() || !blocks.get().isEmpty() || vines.get() || textureRotations.get()) BlockRenderEvent.reloadChunks();
	}
}
