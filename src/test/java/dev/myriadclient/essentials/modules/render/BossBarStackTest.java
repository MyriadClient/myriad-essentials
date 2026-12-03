package dev.myriadclient.essentials.modules.render;

import net.minecraft.network.chat.Component;
import net.minecraft.world.BossEvent;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Stack: bars alike in name, colour and style drawn once, at the lowest health, where the first of them was. */
class BossBarStackTest {
	private static BossEvent bar(String name, BossEvent.BossBarColor color, BossEvent.BossBarOverlay overlay, float progress) {
		BossEvent b = new BossEvent(UUID.randomUUID(), Component.literal(name), color, overlay) {};
		b.setProgress(progress);
		return b;
	}

	@Test
	void stacksAlikeBars() {
		BossEvent wither1 = bar("Wither", BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS, 0.9f);
		BossEvent dragon = bar("Ender Dragon", BossEvent.BossBarColor.PINK, BossEvent.BossBarOverlay.PROGRESS, 1);
		BossEvent wither2 = bar("Wither", BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS, 0.4f);
		BossEvent wither3 = bar("Wither", BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS, 0.6f);
		// Same name, other colour or style: kept apart.
		BossEvent blueWither = bar("Wither", BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.PROGRESS, 0.5f);
		BossEvent notchedWither = bar("Wither", BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_10, 0.5f);

		Map<BossEvent, Integer> counts = new IdentityHashMap<>();
		List<BossEvent> shown = BossBarStack.stack(List.of(wither1, dragon, wither2, wither3, blueWither, notchedWither), counts);

		assertEquals(List.of(wither2, dragon, blueWither, notchedWither), shown);
		assertSame(wither2, shown.getFirst());
		assertEquals(3, counts.get(wither2));
		assertNull(counts.get(dragon));
		assertNull(counts.get(blueWither));
		assertEquals(1, counts.size());
	}
}
