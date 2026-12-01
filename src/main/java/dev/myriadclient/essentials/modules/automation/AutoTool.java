package dev.myriadclient.essentials.modules.automation;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Priority;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.AttackEvent;
import dev.myriadclient.api.event.events.BlockBreakEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.item.ItemInfo;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.player.Interactions;
import dev.myriadclient.api.player.Mining;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.DoubleSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.module.Modules;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.enchantment.Enchantment;
import org.jspecify.annotations.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.ToDoubleFunction;

/**
 * Switches to the best tool for the block you're mining (Silk Touch for blocks that break at once or that no tool
 * mines faster, glass among them; with Prefer, a Silk Touch or Fortune tool before a faster one), and optionally the best weapon when you attack. It picks Packet Mine's tools too:
 * with it off, Packet Mine mines with what you hold. Silent mode
 * swaps only on the server, so your hotbar doesn't move and mining still runs at the tool's speed; otherwise it selects
 * the tool and (with Swap Back) returns to your previous slot when you stop. Tools about to break are left alone.
 * A better tool in your inventory is brought into the hotbar (an empty slot, over a worse tool, or over building
 * blocks); while you move, your keys are released for a tick first, since Grim (2b2t) refuses inventory clicks while
 * you move. Tools and weapons worn down to Preserve are put aside to be mended: Packet Mine and other breaks pass them
 * over too.
 */
public class AutoTool extends Module {
	private final BoolSetting silent = sgGeneral.bool("Silent").description("Swap on the server only; your selected slot stays put.").defaultValue(true).build();
	private final BoolSetting swapBack = sgGeneral.bool("Swap Back").description("Go back to the slot you had when you stop mining.").defaultValue(true)
		.visible(() -> !silent.get()).build();
	private final BoolSetting weapon = sgGeneral.bool("Weapon").description("Switch to your best weapon when you attack.").build();
	private final EnumSetting<Prefer> prefer = sgGeneral.oneOf("Prefer", Prefer.SPEED).description("Which tool mines a block that tools "
		+ "with either enchantment can (a pickaxe with Silk Touch or with Fortune): the fastest, Silk Touch (the block itself: ores, ender "
		+ "chests, glass), or Fortune (more from ores). Packet Mine picks the same.").build();
	private final DoubleSetting preserve = sgGeneral.decimal("Preserve").description("Put tools and weapons with less durability than this (%) aside, to be mended.").defaultValue(3).range(0, 50).decimals(0).build();

	public enum Prefer {
		SPEED, SILK_TOUCH, FORTUNE
	}

	private boolean holding;
	private int previousSlot = -1, holdTicks;

	public AutoTool() {
		super(Tags.AUTOMATION, "Auto Tool", "Switches to the best tool for what you're mining.");
	}

	@Override
	protected void onEnable() {
		Myriad.inventory().spare(this, s -> ItemInfo.armorSlot(s) == null && worn(s));
	}

	@Override
	protected void onDisable() {
		stop();
		Myriad.inventory().spare(this, null);
	}

	/**
	 * After the others: Packet Mine cancels the clicks it mines itself, and the breaking service picks their tool (while
	 * this module is on; off, Packet Mine mines with what you hold), so Auto Tool never hears of them (its own hold would
	 * fight the service's, a slot switch each way every few ticks).
	 */
	@Subscribe(priority = Priority.LOW)
	private void onStart(BlockBreakEvent.Start e) {
		equipFor(e.pos());
	}

	@Subscribe(priority = Priority.LOW)
	private void onProgress(BlockBreakEvent.Progress e) {
		equipFor(e.pos());
	}

	@Subscribe
	private void onAttack(AttackEvent e) {
		if (!weapon.get() || !inGame()) return;
		int slot = Myriad.inventory().bestInHotbar(this::weaponScore);
		if (slot >= 0) use(slot, 4);
	}

	/** At the start of the tick, so switching back goes out before movement, where vanilla switches slots. */
	@Subscribe
	private void onTick(TickEvent.Pre e) {
		if (!inGame()) {
			stop();
			return;
		}
		if (holdTicks > 0) holdTicks--;
		if (holdTicks == 0 && !Interactions.isMining()) stop();
	}

	private void equipFor(BlockPos pos) {
		if (!inGame() || mc.player.isCreative()) return;
		BlockState state = mc.level.getBlockState(pos);
		boolean silk = wantsSilk(state, pos);
		ResourceKey<Enchantment> preferred = preferred(prefer.get());
		// A tool with the preferred enchantment that mines the block goes first, the fastest of them.
		ToDoubleFunction<ItemStack> score = s -> silk && !worn(s) && ItemInfo.enchantmentLevel(s, Enchantments.SILK_TOUCH) > 0 ? 10_000
			: preferred != null && mines(s, state) && !worn(s) && ItemInfo.enchantmentLevel(s, preferred) > 0 ? 5_000 + toolScore(s, state)
			: toolScore(s, state);
		int slot = Myriad.inventory().bestInHotbar(score);
		int best = Myriad.inventory().bestInInventory(score);
		if (best >= 9) {
			// Better than anything in the hotbar: borrow it (a worse tool makes room; a tick later while you move). It
			// goes back to the inventory once you stop mining.
			int pulled = Myriad.inventory().borrow(this, best, s -> score.applyAsDouble(s) > 0);
			if (pulled >= 0) slot = pulled;
		}
		if (slot >= 0) {
			Myriad.inventory().borrow(this, slot, null);
			use(slot, 2);
		} else if (holding) {
			// Nothing to mine it with yet (a better tool still on its way from the inventory): not the weapon a fight
			// left held, which mines no faster than a hand and keeps the breaking service from holding its tool.
			stop();
		}
	}

	/** Puts {@code slot} in hand (on the server only when silent) for at least {@code ticks}. */
	private void use(int slot, int ticks) {
		holdTicks = Math.max(holdTicks, ticks);
		if (silent.get()) {
			if (Myriad.inventory().hold(this, slot, ticks + 20)) holding = true;
			return;
		}
		int selected = mc.player.getInventory().getSelectedSlot();
		if (selected == slot) return;
		if (previousSlot < 0) previousSlot = selected;
		Myriad.inventory().select(slot);
	}

	private void stop() {
		if (holding) {
			holding = false;
			Myriad.inventory().release(this);
		}
		if (previousSlot >= 0 && mc.player != null && swapBack.get()) Myriad.inventory().select(previousSlot);
		previousSlot = -1;
	}

	/**
	 * Whether a Silk Touch tool should mine {@code state}, when you have one: a block that breaks at once (a flower, glow
	 * lichen, grass) or that no tool mines faster than a hand (glass, a pane). Not where a tool is faster (ores, stone),
	 * so a Silk Touch pickaxe doesn't take a diamond ore's diamonds. As core's breaking service picks for Packet Mine.
	 */
	private boolean wantsSilk(BlockState state, BlockPos pos) {
		if (state.getDestroySpeed(mc.level, pos) == 0) return true;
		var inv = mc.player.getInventory();
		for (int i = 0; i < 36; i++) if (inv.getItem(i).getDestroySpeed(state) > 1) return false;
		return true;
	}

	/** The enchantment {@code prefer} puts first, or null for the fastest tool. */
	private static @Nullable ResourceKey<Enchantment> preferred(Prefer prefer) {
		return switch (prefer) {
			case SPEED -> null;
			case SILK_TOUCH -> Enchantments.SILK_TOUCH;
			case FORTUNE -> Enchantments.FORTUNE;
		};
	}

	/** The enchantment Auto Tool (on) puts first, for the breaking service's tool choice (Packet Mine); null for none. */
	public static @Nullable ResourceKey<Enchantment> preferredEnchantment() {
		AutoTool m = Modules.get(AutoTool.class);
		return m != null && m.isEnabled() ? preferred(m.prefer.get()) : null;
	}

	/** Whether {@code s} mines {@code state} faster than a hand and gets its drops. */
	private static boolean mines(ItemStack s, BlockState state) {
		return s.getDestroySpeed(state) > 1 && (!state.requiresCorrectToolForDrops() || s.isCorrectToolForDrops(state));
	}

	/** How fast {@code s} mines {@code state}, with a bonus for actually getting the drops; 0 for no better than a hand. */
	private double toolScore(ItemStack s, BlockState state) {
		if (s.isEmpty() || worn(s)) return 0;
		double speed = s.getDestroySpeed(state);
		if (speed <= 1) return 0;
		int eff = Mining.efficiency(s);
		if (eff > 0) speed += eff * eff + 1;
		return speed + (state.requiresCorrectToolForDrops() && s.isCorrectToolForDrops(state) ? 1000 : 0);
	}

	private double weaponScore(ItemStack s) {
		if (s.isEmpty() || worn(s)) return 0;
		double damage = s.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).compute(Attributes.ATTACK_DAMAGE, 1, EquipmentSlot.MAINHAND);
		if (damage <= 1) return 0;
		int sharpness = ItemInfo.enchantmentLevel(s, Enchantments.SHARPNESS);
		return damage + (sharpness > 0 ? 0.5 * sharpness + 0.5 : 0);
	}

	private boolean worn(ItemStack s) {
		return s.isDamageableItem() && ItemInfo.durabilityFraction(s) * 100 < preserve.get();
	}
}
