package dev.myriadclient.essentials.modules.player;

import net.fabricmc.fabric.impl.networking.CommonRegisterPayload;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
import net.minecraft.network.protocol.login.custom.DiscardedQueryAnswerPayload;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a server is told on joining: Fabric API's channels and nothing of other mods (what Fabric API 0.166 and the
 * dev client's mods register), or a vanilla client's brand alone.
 */
class ServerSpoofTest {
	/** The Fabric API module ids among the namespaces below. */
	private static final Predicate<Identifier> FABRIC_API = id -> ServerSpoof.fabricApiChannel(id, Set.of("fabric-menu-api-v1")::contains);
	/** Fabric API's play channels and the dev client's mods' (Xaero's maps and their library). */
	private static final List<Identifier> PLAY = ids("fabric:recipe_sync", "xaerominimap:main", "fabric-menu-api-v1:open_screen",
		"xaeroworldmap:main", "fabric:attachment_sync_v1", "xaerolib:main");

	@Test
	void fabricApiChannels() {
		for (String s : List.of("fabric:registry/sync", "fabric:extended_block_particle_option_sync", "fabric-menu-api-v1:open_screen", "c:version",
			"c:register")) {
			assertTrue(FABRIC_API.test(id(s)), s);
		}
		// Other mods, one named like a Fabric API module, and the "c" namespace other mods share.
		for (String s : List.of("xaerominimap:main", "servux:litematics", "fabric-language-kotlin:x", "c:other", "minecraft:brand")) {
			assertFalse(FABRIC_API.test(id(s)), s);
		}
	}

	@Test
	void registerKeepsOnlyFabricApi() {
		RegistrationPayload out = registration(ServerSpoof.filter(register(RegistrationPayload.REGISTER, PLAY), false, FABRIC_API));
		assertEquals(RegistrationPayload.REGISTER, out.type());
		assertEquals(ids("fabric:recipe_sync", "fabric-menu-api-v1:open_screen", "fabric:attachment_sync_v1"), out.channels());

		// A list of Fabric API's alone goes out as it is; one of mods alone (Litematica's late register) not at all.
		Packet<?> fabricOnly = register(RegistrationPayload.REGISTER, ids("fabric:recipe_sync"));
		assertSame(fabricOnly, ServerSpoof.filter(fabricOnly, false, FABRIC_API));
		assertNull(ServerSpoof.filter(register(RegistrationPayload.REGISTER, ids("servux:litematics")), false, FABRIC_API));
		assertNull(ServerSpoof.filter(register(RegistrationPayload.UNREGISTER, ids("servux:litematics")), false, FABRIC_API));
	}

	@Test
	void commonRegisterAlwaysAnswers() {
		Packet<?> in = custom(new CommonRegisterPayload(1, "play", Set.copyOf(PLAY)));
		CommonRegisterPayload out = (CommonRegisterPayload) assertInstanceOf(ServerboundCustomPayloadPacket.class, ServerSpoof.filter(in, false, FABRIC_API)).payload();
		assertEquals(1, out.version());
		assertEquals("play", out.protocol());
		assertEquals(Set.copyOf(ids("fabric:recipe_sync", "fabric-menu-api-v1:open_screen", "fabric:attachment_sync_v1")), out.channels());

		// The server waits for the answer, so it goes even with nothing in it.
		Packet<?> modsOnly = custom(new CommonRegisterPayload(1, "configuration", Set.of(id("xaerominimap:main"))));
		CommonRegisterPayload empty = (CommonRegisterPayload) assertInstanceOf(ServerboundCustomPayloadPacket.class, ServerSpoof.filter(modsOnly, false, FABRIC_API)).payload();
		assertTrue(empty.channels().isEmpty());
	}

	@Test
	void brand() {
		Packet<?> fabric = custom(new BrandPayload("fabric"));
		assertSame(fabric, ServerSpoof.filter(fabric, false, FABRIC_API));
		assertEquals("fabric", brand(ServerSpoof.filter(custom(new BrandPayload("fabric,somemod")), false, FABRIC_API)));
		assertEquals("vanilla", brand(ServerSpoof.filter(fabric, true, FABRIC_API)));
	}

	@Test
	void modPayloadsStayHome() {
		Packet<?> fabricApi = custom(new TestPayload("fabric:registry/sync/complete"));
		assertSame(fabricApi, ServerSpoof.filter(fabricApi, false, FABRIC_API));
		assertNull(ServerSpoof.filter(custom(new TestPayload("xaerominimap:main")), false, FABRIC_API));
	}

	@Test
	void vanillaSendsOnlyItsBrand() {
		assertNull(ServerSpoof.filter(register(RegistrationPayload.REGISTER, PLAY), true, FABRIC_API));
		assertNull(ServerSpoof.filter(custom(new CommonRegisterPayload(1, "play", Set.copyOf(PLAY))), true, FABRIC_API));
		assertNull(ServerSpoof.filter(custom(new TestPayload("c:version")), true, FABRIC_API));
		assertNull(ServerSpoof.filter(custom(new TestPayload("fabric:registry/sync/complete")), true, FABRIC_API));
	}

	@Test
	void loginAnswersNotUnderstood() {
		Packet<?> modAnswer = new ServerboundCustomQueryAnswerPacket(7, DiscardedQueryAnswerPayload.INSTANCE);
		ServerboundCustomQueryAnswerPacket out = assertInstanceOf(ServerboundCustomQueryAnswerPacket.class, ServerSpoof.filter(modAnswer, false, FABRIC_API));
		assertEquals(7, out.transactionId());
		assertNull(out.payload());
		Packet<?> plain = new ServerboundCustomQueryAnswerPacket(8, null);
		assertSame(plain, ServerSpoof.filter(plain, true, FABRIC_API));
	}

	private record TestPayload(Type<TestPayload> type) implements CustomPacketPayload {
		TestPayload(String id) {
			this(new Type<>(id(id)));
		}
	}

	private static Packet<?> register(CustomPacketPayload.Type<RegistrationPayload> type, List<Identifier> channels) {
		return custom(new RegistrationPayload(type, channels));
	}

	private static RegistrationPayload registration(Packet<?> packet) {
		return (RegistrationPayload) assertInstanceOf(ServerboundCustomPayloadPacket.class, packet).payload();
	}

	private static String brand(Packet<?> packet) {
		return ((BrandPayload) assertInstanceOf(ServerboundCustomPayloadPacket.class, packet).payload()).brand();
	}

	private static Packet<?> custom(CustomPacketPayload payload) {
		return new ServerboundCustomPayloadPacket(payload);
	}

	private static Identifier id(String s) {
		return Identifier.parse(s);
	}

	private static List<Identifier> ids(String... s) {
		return List.of(s).stream().map(ServerSpoofTest::id).toList();
	}
}
