package dev.myriadclient.essentials.modules.render;

import net.minecraft.world.BossEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** No Render's Boss Bar set to Stack: boss bars that look the same drawn once, with a count. Used by BossHealthOverlayMixin. */
public final class BossBarStack {
	/**
	 * What makes boss bars look the same; their progress may differ. The name as shown: a mob's carries a hover with its
	 * own id, so no two would match as components.
	 */
	private record Look(String name, BossEvent.BossBarColor color, BossEvent.BossBarOverlay overlay) {}

	private BossBarStack() {
	}

	/**
	 * {@code bars} with each set that looks the same (name, colour and style) as one, in the place of the first of them.
	 * The one with the lowest health stands for its set: the fight nearest its end is the one to watch. How many each
	 * stands for goes in {@code counts} (nothing for a bar alone).
	 */
	public static <E extends BossEvent> List<E> stack(Collection<E> bars, Map<E, Integer> counts) {
		Map<Look, Integer> at = new HashMap<>();
		List<E> shown = new ArrayList<>(bars.size());
		for (E bar : bars) {
			Integer i = at.putIfAbsent(new Look(bar.getName().getString(), bar.getColor(), bar.getOverlay()), shown.size());
			if (i == null) {
				shown.add(bar);
				continue;
			}
			E was = shown.get(i);
			Integer n = counts.remove(was);
			E lower = bar.getProgress() < was.getProgress() ? bar : was;
			shown.set(i, lower);
			counts.put(lower, n == null ? 2 : n + 1);
		}
		return shown;
	}
}
