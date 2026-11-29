package dev.myriadclient.essentials.effects;

import dev.myriadclient.api.render.HighlightStyle;
import dev.myriadclient.api.setting.SettingColor;
import dev.myriadclient.api.ui.BackdropEffect;
import net.minecraft.resources.Identifier;

import java.time.LocalDate;
import java.time.Month;

/**
 * The background effects Essentials adds (Theme, then Background: Style): film grain, halftone dither and snow. Each is
 * a shader in {@code assets/myriad-essentials/shaders/effects/}, which reads these options in the order they're built,
 * each as 0 to 1 across its range; keep the two in step. Snow is there only over the holidays, as the Default style
 * then, with a matching highlight fill ({@code shaders/fill/snow.fsh}).
 */
public final class BackgroundEffects {
	private BackgroundEffects() {
	}

	public static void register() {
		BackdropEffect.register(id("grain"), "Grain", o -> {
			o.decimal("Amount").description("How far each speck lightens or darkens the background.").defaultValue(0.06).range(0.01, 0.3).decimals(2).build();
			o.integer("Size").description("Each speck's size, in pixels.").defaultValue(1).range(1, 6).build();
			o.bool("Moving").description("Grain that moves, like film.").defaultValue(false).build();
		});
		BackdropEffect.register(id("dither"), "Dither", o -> {
			o.color("Color").description("The dots' colour; their strength is its alpha.")
				.defaultValue(SettingColor.role(SettingColor.Mode.SECONDARY, 0xB0)).build();
			o.decimal("Amount").description("How much of the background the wisps cover.").defaultValue(0.6).range(0.1, 1).decimals(2).build();
			o.decimal("Size").description("Each dot's size, in pixels.").defaultValue(1).range(1, 4).decimals(1).build();
			o.decimal("Scale").description("How big the wisps are.").defaultValue(1).range(0.5, 3).decimals(1).build();
			o.bool("Drift").description("The wisps drift slowly.").defaultValue(true).build();
		});
		// Snow, and the matching highlight fill, only over the holidays: out of season they aren't listed at all (a theme
		// that picked Snow draws Plain then, and keeps the choice for next year). Asked when the game starts.
		if (holidays()) {
			BackdropEffect.register(id("snow"), "Snow", o -> {
				o.color("Color").description("The snow's colour; the flakes' strength is its alpha.").defaultValue(SettingColor.of(0xE6F2F6FF)).build();
				o.decimal("Amount").description("How many flakes fall.").defaultValue(0.55).range(0.1, 1).decimals(2).build();
				o.decimal("Size").description("How big the flakes are; each one is its own size.").defaultValue(1).range(0.5, 2).decimals(1).build();
				o.decimal("Speed").description("How fast they fall.").defaultValue(0.8).range(0.2, 2).decimals(1).build();
				o.bool("Settle").description("A low drift builds up along each window's bottom edge (never over its last row).").defaultValue(true).build();
				o.decimal("Depth").description("How deep it settles, in pixels of a 540-tall screen (more on bigger ones).").defaultValue(6).range(2, 9).decimals(0).build();
			}).defaultWhen(BackgroundEffects::holidays);
			// The same snowfall for highlights (Render: Fill): falling flakes only, so the block or mob under it still reads.
			HighlightStyle.Fill.custom(Identifier.fromNamespaceAndPath("myriad-essentials", "fill/snow"), "Snow");
		}
	}

	/**
	 * Whether it's the holidays (1 December to 6 January), when Snow is the Default background. The JVM property
	 * {@code myriad.essentials.snow} ({@code on} or {@code off}) overrides the date, to see it at any time of year.
	 */
	static boolean holidays() {
		// Asked each frame a background is drawn: the date is looked at once a minute.
		long now = System.currentTimeMillis();
		if (now - checkedAt > 60_000) {
			checkedAt = now;
			isHolidays = holidaysOn(LocalDate.now(), System.getProperty("myriad.essentials.snow"));
		}
		return isHolidays;
	}

	private static long checkedAt = Long.MIN_VALUE / 2;
	private static boolean isHolidays;

	static boolean holidaysOn(LocalDate day, String forced) {
		if ("on".equals(forced)) return true;
		if ("off".equals(forced)) return false;
		return day.getMonth() == Month.DECEMBER || (day.getMonth() == Month.JANUARY && day.getDayOfMonth() <= 6);
	}

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath("myriad-essentials", "effects/" + name);
	}
}
