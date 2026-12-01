package dev.myriadclient.essentials.modules.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Short enchantment names: a one-word one's first three letters, a longer one's initials, so none look alike. */
class NametagsTest {
	@Test
	void shortNames() {
		assertEquals("Pro", Nametags.shortName("protection"));
		assertEquals("BP", Nametags.shortName("blast_protection"));
		assertEquals("FP", Nametags.shortName("fire_protection"));
		assertEquals("PP", Nametags.shortName("projectile_protection"));
		assertEquals("Unb", Nametags.shortName("unbreaking"));
		assertEquals("FF", Nametags.shortName("feather_falling"));
		assertEquals("BC", Nametags.shortName("binding_curse"));
		assertEquals("LS", Nametags.shortName("luck_of_the_sea"));
	}
}
