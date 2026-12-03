package dev.myriadclient.essentials.modules.render;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.PacketEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Modules;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.DoubleSetting;
import dev.myriadclient.api.setting.EnumSetting;
import dev.myriadclient.api.setting.IntSetting;
import dev.myriadclient.api.setting.SettingGroup;
import dev.myriadclient.api.setting.StringListSetting;
import dev.myriadclient.api.util.ColorUtil;
import dev.myriadclient.api.util.RateCounter;
import net.minecraft.ChatFormatting;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket;
import net.minecraft.world.entity.player.ChatVisiblity;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Chat as you want it: in the theme's font and colours, filtered, repeats stacked, more of it kept. What Minecraft's own
 * Chat Settings have (size, width, heights, opacities, line spacing) is kept in step with them while it's on, each
 * tick: a change on either side is copied to the other, so they're the same setting seen in two places. The rest is the
 * module's own, read by the chat mixins (ChatComponentMixin, ChatBackgroundMixin, ChatTextShadowMixin). That includes
 * what's shown, which only changes what you see: Minecraft's own Chat option also tells the server, which then ignores
 * your commands. Joins/Leaves adds {@code [+] name} and {@code [-] name} lines from the player list's packets. Off,
 * chat is Minecraft's.
 */
public class Chat extends Module {
	/** A server's chat line: {@code <name> message}. */
	private static final Pattern CHAT_LINE = Pattern.compile("^<[^<>\\s]{1,32}> ");
	/** Ticks a change is saved to Minecraft's options after (a slider dragged changes it every frame). */
	private static final int SAVE_TICKS = 20;
	/**
	 * How long after a login or respawn player list changes aren't joins: the server (or a proxy moving you between
	 * servers, as 2b2t's queue hands you on) sends its whole list then, maybe in more than one packet.
	 */
	private static final long LIST_QUIET_MS = 3000;
	/** Join and leave lines shown at most per {@link #FLOOD_MS}: a restart or a queue emptying is a flood. */
	private static final int FLOOD_LINES = 5;
	private static final long FLOOD_MS = 5000;

	public enum Font {
		MINECRAFT, THEME
	}

	public enum Background {
		THEME, MINECRAFT, NONE
	}

	public enum Shown {
		ALL, WHILE_OPEN, COMMANDS_ONLY, HIDDEN
	}

	public enum JoinsLeaves {
		NONE, JOINS, LEAVES, BOTH
	}

	private final SettingGroup sgLook = settings.group("Look");
	public final EnumSetting<Font> font = sgLook.oneOf("Font", Font.THEME).description("Theme: the theme's font. Minecraft: its own.")
		.onChanged(v -> rescale()).build();
	public final DoubleSetting size = sgLook.decimal("Size").description("How large chat's text is.").defaultValue(1.0).range(0, 1).decimals(2).build();
	public final IntSetting width = sgLook.integer("Width").description("In GUI pixels.").defaultValue(320).range(40, 320).build();
	public final IntSetting height = sgLook.integer("Height").description("While chat is open, in GUI pixels.").defaultValue(180).range(20, 180).build();
	public final IntSetting heightClosed = sgLook.integer("Height Closed").description("While chat is closed, in GUI pixels.").defaultValue(90).range(20, 180).build();
	public final DoubleSetting textOpacity = sgLook.decimal("Text Opacity").description("How solid chat's text is, from invisible (0) to fully opaque (1).").defaultValue(1.0).range(0, 1).decimals(2).build();
	public final DoubleSetting backgroundOpacity = sgLook.decimal("Background Opacity").description("How solid the background behind chat's lines is.").defaultValue(0.5).range(0, 1).decimals(2).build();
	public final DoubleSetting lineSpacing = sgLook.decimal("Line Spacing").description("Extra room between chat's lines.").defaultValue(0.0).range(0, 1).decimals(2).build();
	public final EnumSetting<Background> background = sgLook.oneOf("Background", Background.THEME)
		.description("What chat's lines are drawn on: the theme's window colour, Minecraft's black, or nothing.").build();
	public final BoolSetting shadow = sgLook.bool("Text Shadow").description("Draw a shadow under chat's text.").defaultValue(true).build();

	private final SettingGroup sgMessages = settings.group("Messages");
	public final EnumSetting<Shown> shown = sgMessages.oneOf("Shown", Shown.ALL).description("What you see, not what you can send: all messages; all, only while chat is open; "
		+ "only commands' answers (no player chat, also a server's own <name> lines, as 2b2t sends chat); or none.").onChanged(v -> rescale()).build();
	public final StringListSetting filters = sgMessages.stringList("Filters")
		.description("Messages containing any of these are hidden (a pattern in /slashes/ is a regular expression; case doesn't matter).")
		.onChanged(v -> rescale()).build();
	public final BoolSetting stackRepeats = sgMessages.bool("Stack Repeats").description("The same message again shows once, with (x2), (x3).")
		.defaultValue(true).build();
	public final IntSetting history = sgMessages.integer("History").description("Messages kept to scroll back through (Minecraft keeps 100).")
		.defaultValue(1000).range(100, 10000).build();
	public final EnumSetting<JoinsLeaves> joinsLeaves = sgMessages.oneOf("Joins/Leaves", JoinsLeaves.NONE).description("A [+] name line as a player joins the "
		+ "server, [-] name as one leaves; not for the whole list a server sends as you join, and only a few at a time.")
		.onChanged(v -> seedPlayers()).build();
	/** Whether Minecraft's Chat option has been checked, once, for a hidden value an older config's Shown left in it. */
	private final BoolSetting chatOptionFreed = sgMessages.bool("Chat Option Freed").visible(() -> false).build();

	/** Chat is drawing (ChatComponentMixin): its text shadow and background follow the settings. */
	public static boolean drawing;

	private final List<Link<?>> links = new ArrayList<>();
	/** Each link's value here when last in step, to tell which side changed. */
	private Object[] last = new Object[0];
	private int saveIn = -1;
	private @Nullable List<String> filterSource;
	private List<Pattern> patterns = List.of();

	/** Who's in the player list, by UUID: a leave's packet only says who, and the game forgets the name as it takes it. */
	private final Map<UUID, String> players = new ConcurrentHashMap<>();
	private volatile long quietUntil;
	private final RateCounter joinLines = new RateCounter(FLOOD_MS);
	/** Joins and leaves a flood kept out, said in one line once it's over. */
	private final AtomicInteger skipped = new AtomicInteger();
	private volatile long skippedAt;

	public Chat() {
		super(Tags.RENDER, "Chat", "Draws chat in the theme's font and colours, filtered, repeats stacked, more kept; Minecraft's Chat Settings here too.");
	}

	@Override
	protected void onEnable() {
		last = new Object[links.size()];
		rescale();
		seedPlayers();
	}

	@Override
	protected void onDisable() {
		drawing = false;
		rescale();
	}

	/** A setting here and the Minecraft option it is, with the value as each holds it. */
	private record Link<T>(Supplier<T> mine, Consumer<T> setMine, Function<Options, OptionInstance<Double>> option,
	                       Function<T, Double> toOption, Function<Double, T> fromOption) {
		/** True if they differed and were brought back in step: {@code last} says which changed since. */
		boolean sync(Options o, Object[] last, int i) {
			T mine = mine().get();
			double theirs = option().apply(o).get();
			if (last[i] == null) last[i] = mine;
			if (!mine.equals(last[i])) {
				// Changed here: to Minecraft's.
				option().apply(o).set(toOption().apply(mine));
				last[i] = mine;
				return true;
			}
			T fromTheirs = fromOption().apply(theirs);
			if (!fromTheirs.equals(mine)) {
				// Changed in Minecraft's own settings (or on start): to here.
				setMine().accept(fromTheirs);
				last[i] = mine().get();
			}
			return false;
		}
	}

	private void link() {
		links.add(new Link<>(size::get, size::set, Options::chatScale, v -> v, v -> v));
		links.add(pixels(width, Options::chatWidth, 280, 40));
		links.add(pixels(height, Options::chatHeightFocused, 160, 20));
		links.add(pixels(heightClosed, Options::chatHeightUnfocused, 160, 20));
		links.add(fraction(textOpacity, Options::chatOpacity));
		links.add(fraction(backgroundOpacity, Options::textBackgroundOpacity));
		links.add(fraction(lineSpacing, Options::chatLineSpacing));
		last = new Object[links.size()];
	}

	private static Link<Double> fraction(DoubleSetting s, Function<Options, OptionInstance<Double>> option) {
		return new Link<>(s::get, s::set, option, v -> v, v -> Math.round(v * 100) / 100.0);
	}

	/** Minecraft keeps widths and heights as a fraction: {@code span} pixels over {@code min}. */
	private static Link<Integer> pixels(IntSetting s, Function<Options, OptionInstance<Double>> option, int span, int min) {
		return new Link<>(s::get, s::set, option, px -> (px - min) / (double) span, f -> (int) Math.round(f * span + min));
	}

	@Subscribe
	private void onTick(TickEvent.Post e) {
		if (mc.options == null) return;
		if (links.isEmpty()) link();
		boolean changed = false;
		for (int i = 0; i < links.size(); i++) changed |= links.get(i).sync(mc.options, last, i);
		changed |= freeChatOption(mc.options);
		if (changed) saveIn = SAVE_TICKS;
		if (saveIn >= 0 && saveIn-- == 0) mc.options.save();
		if (skipped.get() > 0 && System.currentTimeMillis() - skippedAt > FLOOD_MS) {
			int n = skipped.getAndSet(0);
			addLine(Component.literal(n + " more joins and leaves not shown (too many at once)").withStyle(ChatFormatting.GRAY));
		}
	}

	// ---- joins and leaves -------------------------------------------------------------------------------------------

	/**
	 * Joins and leaves from the player list's packets, on the network thread. A packet with more than one player in it
	 * is a whole list (the one sent as you join, or again as 2b2t's queue hands you to the server, or a proxy clearing
	 * the last server's), and so is anything in the moments after a login or respawn: neither is said. Players a server
	 * adds without listing them (NPCs, for their skins) don't count.
	 */
	@Subscribe(packets = {ClientboundPlayerInfoUpdatePacket.class, ClientboundPlayerInfoRemovePacket.class, ClientboundLoginPacket.class,
		ClientboundRespawnPacket.class, ClientboundStartConfigurationPacket.class})
	private void onPlayerList(PacketEvent.Receive e) {
		JoinsLeaves which = joinsLeaves.get();
		if (which == JoinsLeaves.NONE) return;
		long now = System.currentTimeMillis();
		switch (e.packet()) {
			case ClientboundPlayerInfoUpdatePacket p -> {
				List<ClientboundPlayerInfoUpdatePacket.Entry> added = p.newEntries();
				UUID self = mc.getUser().getProfileId();
				String joined = null;
				for (ClientboundPlayerInfoUpdatePacket.Entry entry : added) {
					if (entry.profile() == null || !entry.listed() || entry.profileId().equals(self)) continue;
					// Already listed: a server sending it again, not a join.
					if (players.put(entry.profileId(), entry.profile().name()) == null) joined = entry.profile().name();
				}
				if (joined != null && added.size() == 1 && now >= quietUntil && which != JoinsLeaves.LEAVES) joinLine(true, joined);
			}
			case ClientboundPlayerInfoRemovePacket p -> {
				String left = null;
				for (UUID id : p.profileIds()) {
					String name = players.remove(id);
					if (name != null) left = name;
				}
				if (left != null && p.profileIds().size() == 1 && now >= quietUntil && which != JoinsLeaves.JOINS) joinLine(false, left);
			}
			case ClientboundRespawnPacket p -> quietUntil = now + LIST_QUIET_MS;
			default -> {
				// A login, or the configuration before one: a new player list comes.
				players.clear();
				quietUntil = now + LIST_QUIET_MS;
			}
		}
	}

	private void joinLine(boolean joined, String name) {
		if (joinLines.count() >= FLOOD_LINES) {
			skipped.incrementAndGet();
			skippedAt = System.currentTimeMillis();
			return;
		}
		joinLines.record();
		Component line = Component.literal(joined ? "[+] " : "[-] ").withStyle(joined ? ChatFormatting.GREEN : ChatFormatting.RED)
			.append(Component.literal(name).withStyle(Myriad.friends().isFriend(name) ? ChatFormatting.AQUA : ChatFormatting.GRAY));
		mc.execute(() -> addLine(line));
	}

	/** A line of the server's kind (no Myriad prefix), as chat filters and stacks it. Render thread. */
	private static void addLine(Component line) {
		if (mc.gui != null && mc.player != null) mc.gui.hud.getChat().addClientSystemMessage(line);
	}

	/** Who's listed now, so those already there are named when they leave. Render thread. */
	private void seedPlayers() {
		players.clear();
		if (joinsLeaves.get() == JoinsLeaves.NONE || mc.getConnection() == null) return;
		UUID self = mc.getUser().getProfileId();
		for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
			if (!info.getProfile().id().equals(self)) players.put(info.getProfile().id(), info.getProfile().name());
		}
	}

	/**
	 * Older configs kept Minecraft's Chat option in step with Shown, so it may still say Commands Only or Hidden, and hiding
	 * chat there makes servers ignore your commands. If it matches Shown, it's set back to on, once.
	 */
	private boolean freeChatOption(Options o) {
		if (chatOptionFreed.get()) return false;
		chatOptionFreed.set(true);
		ChatVisiblity theirs = o.chatVisibility().get();
		boolean setByShown = theirs == ChatVisiblity.SYSTEM && shown.get() == Shown.COMMANDS_ONLY || theirs == ChatVisiblity.HIDDEN && shown.get() == Shown.HIDDEN;
		if (!setByShown) return false;
		o.chatVisibility().set(ChatVisiblity.FULL);
		// The server was told it's off when you joined.
		o.broadcastOptions();
		return true;
	}

	/** Chat's lines are split by the font and width they're drawn at, and shown by the filters: split again. */
	private static void rescale() {
		if (mc.gui != null) mc.gui.hud.getChat().rescaleChat();
	}

	// ---- read by the chat mixins ------------------------------------------------------------------------------------

	/** The module while it's on, else null. */
	public static @Nullable Chat on() {
		Chat m = Modules.get(Chat.class);
		return m != null && m.isEnabled() ? m : null;
	}

	/** Whether chat closed shows nothing (Shown: While Open). */
	public static boolean hiddenClosed() {
		Chat m = on();
		return m != null && m.shown.get() == Shown.WHILE_OPEN;
	}

	/** Whether chat's text has its shadow. */
	public static boolean shadowed() {
		Chat m = on();
		return m == null || m.shadow.get();
	}

	/** The colour for one of chat's black line backgrounds ({@code color}): the theme's window colour, black, or none (0). */
	public static int background(int color) {
		Chat m = on();
		if (m == null || (color & 0xFFFFFF) != 0) return color;
		return switch (m.background.get()) {
			case MINECRAFT -> color;
			case NONE -> 0;
			case THEME -> ColorUtil.withAlpha(Myriad.ui().theme().windowBackground.argb(), ColorUtil.alpha(color));
		};
	}

	/**
	 * Whether {@code message} is shown: chat isn't hidden, none of the filters is in it, and with only commands' answers
	 * shown, it's no player's chat (also a server's own lines, as 2b2t sends chat).
	 */
	public static boolean shown(GuiMessage message) {
		Chat m = on();
		if (m == null) return true;
		if (m.shown.get() == Shown.HIDDEN) return false;
		String text = message.content().getString();
		if (m.shown.get() == Shown.COMMANDS_ONLY && (message.source() == GuiMessageSource.PLAYER || CHAT_LINE.matcher(text).find())) return false;
		List<Pattern> patterns = m.patterns();
		for (Pattern p : patterns) if (p.matcher(text).find()) return false;
		return true;
	}

	/** The filters as patterns, compiled again when they change: /a regex/, else the words as they are; any case. */
	private List<Pattern> patterns() {
		List<String> source = filters.get();
		// The list is changed in place, so it's compared by what's in it.
		if (!source.equals(filterSource)) {
			filterSource = List.copyOf(source);
			List<Pattern> compiled = new ArrayList<>();
			for (String f : source) {
				String s = f.strip();
				if (s.isEmpty()) continue;
				try {
					compiled.add(s.length() > 2 && s.startsWith("/") && s.endsWith("/")
						? Pattern.compile(s.substring(1, s.length() - 1), Pattern.CASE_INSENSITIVE)
						: Pattern.compile(Pattern.quote(s.toLowerCase(Locale.ROOT)), Pattern.CASE_INSENSITIVE));
				} catch (PatternSyntaxException ignored) {
					// A pattern that isn't one filters nothing.
				}
			}
			patterns = compiled;
		}
		return patterns;
	}

	/** How many messages chat keeps. */
	public static int kept() {
		Chat m = on();
		return m != null ? m.history.get() : 100;
	}

	/** Whether the same message again is stacked onto the last. */
	public static boolean stacks() {
		Chat m = on();
		return m != null && m.stackRepeats.get();
	}

	/** Whether chat is in the theme's font. */
	public static boolean themeFont() {
		Chat m = on();
		return m != null && m.font.get() == Font.THEME;
	}

	/**
	 * How tall chat's rows are, before Line Spacing: Minecraft's 9, or 11 in the theme's font, whose ascenders and
	 * descenders (7.5 above the baseline and 2.5 below, at GUI scale 2) don't fit in 9. Only accents on capitals reach
	 * into the row above.
	 */
	public static int rowHeight() {
		return themeFont() ? 11 : 9;
	}
}
