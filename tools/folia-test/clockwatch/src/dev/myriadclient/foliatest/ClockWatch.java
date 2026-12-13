package dev.myriadclient.foliatest;

import io.papermc.paper.threadedregions.ThreadedRegionizer;
import io.papermc.paper.threadedregions.TickRegionScheduler;
import io.papermc.paper.threadedregions.TickRegions;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Powerable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Folia test tools: watches blocks for power changes and reports the timing of each against the region's own clocks,
 * shows the region you're in, and reads or bumps the server-wide entity id counter.
 *
 * <p>Watches are checked from every online player's scheduler (on that player's region thread), not from a location
 * task: Folia's region scheduler holds a chunk ticket while a location task is queued, which would keep the watched
 * area's region alive. So a watch only reports while a player is in its region.
 */
public final class ClockWatch extends JavaPlugin implements Listener {

	private static final class Watch {
		final String name;
		final UUID world;
		final int x, y, z;
		int last = Integer.MIN_VALUE;
		long lastRegion = -1, lastTick = -1;
		// What the boss bars show, written on the watch's region thread and read on every viewer's.
		volatile int shown;
		volatile long region = -1, checkedAt;
		volatile String rise = "-", fall = "-";

		Watch(String name, UUID world, int x, int y, int z) {
			this.name = name;
			this.world = world;
			this.x = x;
			this.y = y;
			this.z = z;
		}
	}

	private static final BossBar.Color[] REGION_COLORS = {BossBar.Color.BLUE, BossBar.Color.GREEN, BossBar.Color.YELLOW,
		BossBar.Color.PURPLE, BossBar.Color.RED, BossBar.Color.PINK};

	private final Map<String, Watch> watches = new ConcurrentHashMap<>();
	/** Every power change in chat as well (it's always in the log). */
	private volatile boolean chat;
	private AtomicInteger entityCounter;
	private File file;

	@Override
	public void onEnable() {
		try {
			Field field = net.minecraft.world.entity.Entity.class.getDeclaredField("ENTITY_COUNTER");
			field.setAccessible(true);
			entityCounter = (AtomicInteger) field.get(null);
		} catch (ReflectiveOperationException e) {
			getLogger().warning("no entity counter: " + e);
		}
		file = new File(getDataFolder(), "watches.yml");
		load();
		getServer().getPluginManager().registerEvents(this, this);
		for (Player player : Bukkit.getOnlinePlayers()) start(player);
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		start(event.getPlayer());
	}

	private void start(Player player) {
		// The player's own boss bars, only ever touched on this player's thread.
		Map<String, BossBar> bars = new HashMap<>();
		player.getScheduler().runAtFixedRate(this, task -> {
			check();
			show(player, bars);
		}, null, 1L, 1L);
	}

	/** One boss bar per watch, rewritten in place: colour by region, filled by power, the last rise and fall. */
	private void show(Player player, Map<String, BossBar> bars) {
		bars.entrySet().removeIf(entry -> {
			if (watches.containsKey(entry.getKey())) return false;
			player.hideBossBar(entry.getValue());
			return true;
		});
		long now = System.currentTimeMillis();
		for (Watch watch : new TreeMap<>(watches).values()) {
			BossBar bar = bars.get(watch.name);
			if (bar == null) {
				bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
				bars.put(watch.name, bar);
				player.showBossBar(bar);
			}
			boolean stale = now - watch.checkedAt > 1000;
			Component name = Component.text(stale
				? watch.name + "   not checked: no player in its region"
				: watch.name + "   " + watch.shown + "   region #" + watch.region + "   ↑ " + watch.rise + "   ↓ " + watch.fall);
			if (!name.equals(bar.name())) bar.name(name);
			float progress = stale ? 0f : watch.shown / 15f;
			if (bar.progress() != progress) bar.progress(progress);
			BossBar.Color color = stale ? BossBar.Color.WHITE : REGION_COLORS[(int) Math.floorMod(watch.region, REGION_COLORS.length)];
			if (bar.color() != color) bar.color(color);
		}
	}

	/** On a player's region thread: every watch this region owns, once per region tick. */
	private void check() {
		ThreadedRegionizer.ThreadedRegion<TickRegions.TickRegionData, TickRegions.TickRegionSectionData> region = TickRegionScheduler.getCurrentRegion();
		if (region == null) return;
		long regionId = region.id;
		long tick = region.getData().getCurrentTick();
		for (Watch watch : watches.values()) {
			World world = Bukkit.getWorld(watch.world);
			if (world == null || !Bukkit.isOwnedByCurrentRegion(world, watch.x >> 4, watch.z >> 4)) continue;
			if (!world.isChunkLoaded(watch.x >> 4, watch.z >> 4)) continue;
			if (watch.lastRegion == regionId && watch.lastTick == tick) continue;
			long previousRegion = watch.lastRegion;
			watch.lastRegion = regionId;
			watch.lastTick = tick;
			if (previousRegion != -1 && previousRegion != regionId) {
				broadcast(Component.text("[" + watch.name + "] now in region #" + regionId + " (was #" + previousRegion + ")", NamedTextColor.GOLD));
			}
			int value = power(world.getBlockAt(watch.x, watch.y, watch.z));
			int old = watch.last;
			watch.last = value;
			watch.shown = value;
			watch.region = regionId;
			watch.checkedAt = System.currentTimeMillis();
			if (old == Integer.MIN_VALUE || old == value) continue;
			ServerLevel level = ((CraftWorld) world).getHandle();
			long redstone = level.getRedstoneGameTime();
			long worldTime = level.getGameTime();
			long ms = System.currentTimeMillis() % 50;
			String edge = "rs%20=" + Math.floorMod(redstone, 20) + " w%20=" + Math.floorMod(worldTime, 20) + " +" + ms + "ms";
			if (value > old) watch.rise = edge;
			else watch.fall = edge;
			if (!chat) {
				getLogger().info("[" + watch.name + "] " + old + "→" + value + "  region #" + regionId + " tick " + tick + "  redstone " + redstone
					+ " (%20=" + Math.floorMod(redstone, 20) + ")  world " + worldTime + " (%20=" + Math.floorMod(worldTime, 20) + ")  +" + ms + "ms");
				continue;
			}
			broadcast(Component.text("[" + watch.name + "] ", NamedTextColor.AQUA)
				.append(Component.text(old + "→" + value, NamedTextColor.WHITE))
				.append(Component.text("  region #" + regionId + " tick " + tick, NamedTextColor.GRAY))
				.append(Component.text("  redstone " + redstone + " (%20=" + Math.floorMod(redstone, 20) + ")", NamedTextColor.YELLOW))
				.append(Component.text("  world " + worldTime + " (%20=" + Math.floorMod(worldTime, 20) + ")", NamedTextColor.GRAY))
				.append(Component.text("  +" + ms + "ms", NamedTextColor.DARK_GRAY)));
		}
	}

	private static int power(Block block) {
		BlockData data = block.getBlockData();
		if (data instanceof AnaloguePowerable analogue) return analogue.getPower();
		if (data instanceof Lightable lightable) return lightable.isLit() ? 15 : 0;
		if (data instanceof Powerable powerable) return powerable.isPowered() ? 15 : 0;
		return block.getBlockPower();
	}

	private void broadcast(Component message) {
		for (Player player : Bukkit.getOnlinePlayers()) player.sendMessage(message);
		getLogger().info(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(message));
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		switch (command.getName()) {
			case "clockwatch" -> clockwatch(sender, args);
			case "regiontime" -> regiontime(sender);
			case "eid" -> sender.sendMessage(entityCounter == null ? "no entity counter" : "last entity id " + entityCounter.get() + ", next " + (entityCounter.get() + 1));
			case "eidbump" -> {
				if (entityCounter == null || args.length != 1) return false;
				int n;
				try {
					n = Integer.parseInt(args[0]);
				} catch (NumberFormatException e) {
					return false;
				}
				if (n < 1 || n > 1_000_000) {
					sender.sendMessage("between 1 and 1000000");
					return true;
				}
				int last = entityCounter.addAndGet(n);
				sender.sendMessage("skipped " + n + " ids, next " + (last + 1));
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private void clockwatch(CommandSender sender, String[] args) {
		if (args.length == 0 || args[0].equals("list")) {
			if (watches.isEmpty()) sender.sendMessage("no watches");
			for (Watch w : watches.values()) {
				World world = Bukkit.getWorld(w.world);
				sender.sendMessage(w.name + ": " + (world == null ? "?" : world.getName()) + " " + w.x + " " + w.y + " " + w.z);
			}
			return;
		}
		if (args[0].equals("chat") && args.length == 2) {
			chat = args[1].equals("on");
			sender.sendMessage("power changes in chat: " + (chat ? "on" : "off (boss bars and the log only)"));
			return;
		}
		if (args[0].equals("clear")) {
			watches.clear();
			save();
			sender.sendMessage("cleared");
			return;
		}
		if (args[0].equals("remove") && args.length == 2) {
			sender.sendMessage(watches.remove(args[1]) != null ? "removed " + args[1] : "no watch " + args[1]);
			save();
			return;
		}
		if (!(sender instanceof Player player)) {
			sender.sendMessage("look at a block in game: /clockwatch <name>");
			return;
		}
		Block block = player.getTargetBlockExact(20);
		if (block == null) {
			sender.sendMessage("look at a block within 20");
			return;
		}
		watches.put(args[0], new Watch(args[0], block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()));
		save();
		sender.sendMessage("watching " + block.getType().getKey().getKey() + " at " + block.getX() + " " + block.getY() + " " + block.getZ() + " as " + args[0]);
	}

	private void regiontime(CommandSender sender) {
		if (!(sender instanceof Player player)) {
			sender.sendMessage("players only: it reports the region you're in");
			return;
		}
		ThreadedRegionizer.ThreadedRegion<TickRegions.TickRegionData, TickRegions.TickRegionSectionData> region = TickRegionScheduler.getCurrentRegion();
		ServerLevel level = ((CraftWorld) player.getWorld()).getHandle();
		long redstone = level.getRedstoneGameTime();
		long worldTime = level.getGameTime();
		TickRegions.RegionStats stats = region.getData().getRegionStats();
		sender.sendMessage("region #" + region.id + " tick " + region.getData().getCurrentTick()
			+ "  redstone " + redstone + " (%20=" + Math.floorMod(redstone, 20) + ")"
			+ "  world " + worldTime + " (%20=" + Math.floorMod(worldTime, 20) + ")"
			+ "  chunks " + stats.getChunkCount() + " players " + stats.getPlayerCount() + " entities " + stats.getEntityCount());
	}

	private synchronized void load() {
		if (!file.exists()) return;
		YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
		for (String name : yml.getKeys(false)) {
			try {
				watches.put(name, new Watch(name, UUID.fromString(yml.getString(name + ".world")),
					yml.getInt(name + ".x"), yml.getInt(name + ".y"), yml.getInt(name + ".z")));
			} catch (RuntimeException e) {
				getLogger().warning("bad watch " + name + ": " + e);
			}
		}
	}

	private synchronized void save() {
		YamlConfiguration yml = new YamlConfiguration();
		for (Watch w : watches.values()) {
			yml.set(w.name + ".world", w.world.toString());
			yml.set(w.name + ".x", w.x);
			yml.set(w.name + ".y", w.y);
			yml.set(w.name + ".z", w.z);
		}
		try {
			getDataFolder().mkdirs();
			yml.save(file);
		} catch (IOException e) {
			getLogger().warning("couldn't save watches: " + e);
		}
	}
}
