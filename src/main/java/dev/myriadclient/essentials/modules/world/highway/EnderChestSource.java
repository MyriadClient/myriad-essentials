package dev.myriadclient.essentials.modules.world.highway;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.item.ItemInfo;
import dev.myriadclient.api.job.MaterialSource;
import dev.myriadclient.api.job.Step;
import dev.myriadclient.api.job.Steps;
import dev.myriadclient.api.service.Containers;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.function.Predicate;

/**
 * Your ender chest, as somewhere to restock from: one you carry is put down beside you and opened ({@link Steps#inItem},
 * which picks it back up with a Silk Touch pickaxe; without one it's passed over), what's wanted is taken out loose, then
 * shulker boxes holding it (as many as your inventory has room to empty, {@link #MOST_BOXES} at most), and once it's
 * back those boxes are emptied as the ones you carry are ({@link MaterialSource#shulkerBoxes()}).
 */
final class EnderChestSource implements MaterialSource {
	static final EnderChestSource INSTANCE = new EnderChestSource();

	/** Most shulker boxes taken out in one go. */
	private static final int MOST_BOXES = 2;
	/** Empty slots kept besides each box taken out: what's in it goes there. */
	private static final int SLOTS_PER_BOX = 6;

	private EnderChestSource() {
	}

	@Override
	public Step<Integer> fetch(Predicate<ItemStack> what, int count) {
		return Step.choose("From your ender chest", () -> {
			int index = Myriad.inventory().findInHotbar(s -> s.is(Items.ENDER_CHEST));
			if (index < 0) index = Myriad.inventory().findInInventory(s -> s.is(Items.ENDER_CHEST));
			if (index < 0) return Step.supply("No ender chest", () -> 0);
			int before = Myriad.inventory().count(what);
			return Steps.inItem(index, view -> takeOut(view, what, count))
				.then(n -> Step.choose("From the boxes", () -> {
					int got = Myriad.inventory().count(what) - before;
					return got >= count || !carriesBoxOf(what) ? Step.supply("Enough", () -> got) : MaterialSource.shulkerBoxes().fetch(what, count - got);
				}))
				.then(n -> Step.supply("Taken", () -> Myriad.inventory().count(what) - before));
		});
	}

	private static Step<Integer> takeOut(Containers.View view, Predicate<ItemStack> what, int count) {
		Predicate<ItemStack> box = s -> ItemInfo.isShulkerBox(s) && held(s, what) > 0;
		return Steps.take(view, what, Containers.Transfer.upTo(count).withoutHotbar()).then(loose -> Step.choose("Boxes", () -> {
			int boxes = Math.min(MOST_BOXES, emptySlots() / SLOTS_PER_BOX);
			if (loose >= count || boxes <= 0 || view.find(box) < 0) return Step.supply("Loose", () -> loose);
			return Steps.take(view, box, Containers.Transfer.upTo(boxes)).then(b -> Step.supply("Loose", () -> loose));
		}));
	}

	private static boolean carriesBoxOf(Predicate<ItemStack> what) {
		return Myriad.inventory().findInInventory(s -> ItemInfo.isShulkerBox(s) && held(s, what) > 0) >= 0
			|| Myriad.inventory().findInHotbar(s -> ItemInfo.isShulkerBox(s) && held(s, what) > 0) >= 0;
	}

	private static int held(ItemStack box, Predicate<ItemStack> what) {
		int n = 0;
		for (ItemStack s : ItemInfo.contents(box)) if (what.test(s)) n += s.getCount();
		return n;
	}

	private static int emptySlots() {
		int n = 0;
		for (int i = 0; i < 36; i++) if (Minecraft.getInstance().player.getInventory().getItem(i).isEmpty()) n++;
		return n;
	}
}
