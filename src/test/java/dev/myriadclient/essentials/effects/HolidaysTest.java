package dev.myriadclient.essentials.effects;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Snow is the Default background from 1 December to 6 January, unless the JVM property says otherwise. */
class HolidaysTest {
	@Test
	void decemberToTwelfthNight() {
		assertFalse(BackgroundEffects.holidaysOn(LocalDate.of(2026, 11, 30), null));
		assertTrue(BackgroundEffects.holidaysOn(LocalDate.of(2026, 12, 1), null));
		assertTrue(BackgroundEffects.holidaysOn(LocalDate.of(2026, 12, 25), null));
		assertTrue(BackgroundEffects.holidaysOn(LocalDate.of(2027, 1, 6), null));
		assertFalse(BackgroundEffects.holidaysOn(LocalDate.of(2027, 1, 7), null));
		assertTrue(BackgroundEffects.holidaysOn(LocalDate.of(2026, 7, 4), "on"));
		assertFalse(BackgroundEffects.holidaysOn(LocalDate.of(2026, 12, 25), "off"));
	}
}
