package dev.myriadclient.essentials.modules.player;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Priority;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.PacketEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.EnumSetting;
import net.fabricmc.fabric.impl.networking.CommonRegisterPayload;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Shows servers a plain Fabric client, so they can't list your mods. On joining, Fabric announces the channel of every
 * mod that talks to servers: minecraft:register in play (and in configuration, and Fabric's c:register, when the server
 * asks). This leaves out all but Fabric API's own, sends the brand as plain "fabric", and keeps the hidden mods quiet:
 * nothing goes out on their channels (a reply to a server's handshake, say), and a mod's answer to a login query
 * becomes the "not understood" that Fabric API and vanilla give. Vanilla goes further, for servers that turn Fabric
 * clients away: the vanilla brand and no channels or Fabric API traffic at all.
 * <p>
 * A hidden mod gets nothing from the server: Xaero's maps lose the server's world ids (maps of its worlds can mix) and
 * its rules, Litematica can't use Servux, and mods that need their server half (voice chat) stop working there.
 * ViaFabricPlus uses no channel and works as before, and so does Myriad: its players know each other by a skin-part bit,
 * which this leaves alone (the Myriad Cape setting decides it). A server keeps what it was told when you joined, so it
 * takes effect from the next join. Singleplayer is left alone.
 */
public class ServerSpoof extends Module {
	private static final Logger LOG = LoggerFactory.getLogger("Myriad Essentials");
	/** Where Fabric announces channels. */
	private static final Identifier REGISTER = Identifier.withDefaultNamespace("register"), UNREGISTER = Identifier.withDefaultNamespace("unregister");
	/** Fabric API's handshake with Fabric and NeoForge servers: its only channels outside its own namespaces. */
	private static final Identifier C_VERSION = Identifier.fromNamespaceAndPath("c", "version"), C_REGISTER = Identifier.fromNamespaceAndPath("c", "register");
	/** Every Fabric API module has this in its metadata; no other mod does. */
	private static final String FABRIC_API_MARK = "fabric-api:module-lifecycle";

	private final EnumSetting<Brand> brand = sgGeneral.oneOf("Brand", Brand.FABRIC).description("Fabric: a client with only Fabric API. Vanilla: "
		+ "no mods at all, for servers that turn Fabric clients away (Fabric API's own server features go too).").build();

	public enum Brand {
		FABRIC, VANILLA
	}

	/** Logged once: this Fabric API's channel lists can't be read, so they're left out. */
	private static volatile boolean warned;

	public ServerSpoof() {
		super(Tags.PLAYER, "Server Spoof", "Shows servers a plain Fabric client, hiding your other mods; their server features (Xaero's map sync, "
			+ "Servux, voice chat) stop working.");
	}

	@Override
	protected void onEnable() {
		if (Myriad.server().address() != null) info("Rejoin to hide your mods here: this server heard about them when you joined.");
	}

	@Override
	public String hudInfo() {
		return EnumSetting.displayName(brand.get());
	}

	@Subscribe(priority = Priority.LOWEST, packets = {ServerboundCustomPayloadPacket.class, ServerboundCustomQueryAnswerPacket.class})
	private void onSend(PacketEvent.Send e) {
		// Your own world's server already has your mods.
		if (Myriad.server().isSingleplayer()) return;
		Packet<?> out = filter(e.packet(), brand.get() == Brand.VANILLA, id -> fabricApiChannel(id, ServerSpoof::isFabricApiModule));
		if (out == null) e.cancel();
		else if (out != e.packet()) e.setPacket(out);
	}

	/**
	 * What a plain client sends in place of {@code packet}: the packet itself, a copy without other mods' channels, or
	 * null for nothing. Only custom payloads and login query answers change.
	 *
	 * @param vanilla   a vanilla client's traffic (just its brand) instead of a Fabric API one's
	 * @param fabricApi whether a channel is Fabric API's
	 */
	static @Nullable Packet<?> filter(Packet<?> packet, boolean vanilla, Predicate<Identifier> fabricApi) {
		if (packet instanceof ServerboundCustomQueryAnswerPacket answer) {
			// Neither Fabric API nor vanilla answers a login query, so an answer can only be a mod's.
			return answer.payload() == null ? packet : new ServerboundCustomQueryAnswerPacket(answer.transactionId(), null);
		}
		if (!(packet instanceof ServerboundCustomPayloadPacket custom)) return packet;
		CustomPacketPayload payload = custom.payload();
		if (payload instanceof BrandPayload sent) {
			String name = vanilla ? "vanilla" : "fabric";
			return sent.brand().equals(name) ? packet : new ServerboundCustomPayloadPacket(new BrandPayload(name));
		}
		// A vanilla client sends nothing but its brand.
		if (vanilla) return null;
		Identifier id = payload.type().id();
		if (id.equals(REGISTER) || id.equals(UNREGISTER) || id.equals(C_REGISTER)) {
			try {
				return Announcements.filter(custom, fabricApi);
			} catch (LinkageError err) {
				// A Fabric API whose lists look different: announcing none gives less away than announcing every mod.
				if (!warned) {
					warned = true;
					LOG.warn("Server Spoof can't read this Fabric API's channel lists, so it sends none", err);
				}
				return null;
			}
		}
		return fabricApi.test(id) ? packet : null;
	}

	/**
	 * Whether a client with only Fabric API has this channel: the "fabric" namespace, a Fabric API module's (as
	 * fabric-menu-api-v1:open_screen), and its c:version and c:register handshake. Other mods may use "c" too.
	 */
	static boolean fabricApiChannel(Identifier id, Predicate<String> fabricApiModule) {
		String namespace = id.getNamespace();
		return namespace.equals("fabric") || id.equals(C_VERSION) || id.equals(C_REGISTER) || namespace.startsWith("fabric-") && fabricApiModule.test(namespace);
	}

	private static boolean isFabricApiModule(String modId) {
		return FabricLoader.getInstance().getModContainer(modId).map(mod -> mod.getMetadata().containsCustomValue(FABRIC_API_MARK)).orElse(false);
	}

	/**
	 * Fabric's channel lists. Only its own payload classes (internal to Fabric API) carry them, so they're only touched
	 * here, where a Fabric API that changed them fails as a {@link LinkageError} the caller catches.
	 */
	private static final class Announcements {
		static @Nullable Packet<?> filter(ServerboundCustomPayloadPacket packet, Predicate<Identifier> keep) {
			if (packet.payload() instanceof RegistrationPayload list) {
				List<Identifier> kept = list.channels().stream().filter(keep).toList();
				if (kept.size() == list.channels().size()) return packet;
				// With nothing left there's nothing to say: a client without channels never registers.
				return kept.isEmpty() ? null : new ServerboundCustomPayloadPacket(new RegistrationPayload(list.type(), kept));
			}
			if (packet.payload() instanceof CommonRegisterPayload list) {
				Set<Identifier> kept = list.channels().stream().filter(keep).collect(Collectors.toSet());
				// Sent even when empty: the server waits for this answer before it goes on.
				return kept.size() == list.channels().size() ? packet
					: new ServerboundCustomPayloadPacket(new CommonRegisterPayload(list.version(), list.protocol(), kept));
			}
			// Some other class on these channels: the list can't be read, so it isn't sent.
			return null;
		}
	}
}
