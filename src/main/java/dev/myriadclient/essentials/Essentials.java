package dev.myriadclient.essentials;

import dev.myriadclient.api.addon.AddonContext;
import dev.myriadclient.api.addon.MyriadAddon;
import dev.myriadclient.api.control.ControlPreset;
import dev.myriadclient.api.integration.Baritone;
import dev.myriadclient.api.module.ModuleGroup;
import dev.myriadclient.api.ui.Icons;
import dev.myriadclient.api.ui.PanelType;
import dev.myriadclient.essentials.effects.BackgroundEffects;
import dev.myriadclient.essentials.dev.InvTest;
import dev.myriadclient.essentials.dev.PortalTest;
import dev.myriadclient.essentials.dev.PrintScene;
import dev.myriadclient.essentials.dev.PrintTest;
import dev.myriadclient.essentials.hud.BindsPanel;
import dev.myriadclient.essentials.hud.BiomePanel;
import dev.myriadclient.essentials.hud.ChestCountPanel;
import dev.myriadclient.essentials.hud.CoordinatesPanel;
import dev.myriadclient.essentials.hud.DirectionPanel;
import dev.myriadclient.essentials.hud.EffectsPanel;
import dev.myriadclient.essentials.hud.FpsPanel;
import dev.myriadclient.essentials.hud.GearPanel;
import dev.myriadclient.essentials.hud.HealthPanel;
import dev.myriadclient.essentials.hud.LookingAtPanel;
import dev.myriadclient.essentials.hud.ModuleListPanel;
import dev.myriadclient.essentials.hud.PingPanel;
import dev.myriadclient.essentials.hud.PlayerCountPanel;
import dev.myriadclient.essentials.hud.RamPanel;
import dev.myriadclient.essentials.hud.SpeedPanel;
import dev.myriadclient.essentials.hud.TotemsPanel;
import dev.myriadclient.essentials.hud.TpsPanel;
import dev.myriadclient.essentials.hud.WatermarkPanel;
import dev.myriadclient.essentials.modules.automation.AntiAfk;
import dev.myriadclient.essentials.modules.automation.AutoEat;
import dev.myriadclient.essentials.modules.automation.AutoMend;
import dev.myriadclient.essentials.modules.automation.AutoPortal;
import dev.myriadclient.essentials.modules.automation.AutoCraft;
import dev.myriadclient.essentials.modules.automation.AutoRename;
import dev.myriadclient.essentials.modules.automation.AutoTrader;
import dev.myriadclient.essentials.modules.automation.AutoFarmer;
import dev.myriadclient.essentials.modules.automation.VillagerRoller;
import dev.myriadclient.essentials.modules.automation.AutoSort;
import dev.myriadclient.essentials.modules.automation.AutoTool;
import dev.myriadclient.essentials.modules.automation.AutoWalk;
import dev.myriadclient.essentials.modules.automation.JunkDropper;
import dev.myriadclient.essentials.modules.automation.Printer;
import dev.myriadclient.essentials.modules.combat.AutoArmor;
import dev.myriadclient.essentials.modules.combat.AutoDisconnect;
import dev.myriadclient.essentials.modules.combat.KillAura;
import dev.myriadclient.essentials.modules.combat.Offhand;
import dev.myriadclient.essentials.modules.combat.Velocity;
import dev.myriadclient.essentials.modules.movement.InventoryMove;
import dev.myriadclient.essentials.modules.movement.NoSlow;
import dev.myriadclient.essentials.modules.movement.RotationLock;
import dev.myriadclient.essentials.modules.movement.elytra.ElytraFly;
import dev.myriadclient.essentials.modules.movement.elytra.ElytraTweaks;
import dev.myriadclient.essentials.modules.movement.elytra.RocketBoost;
import dev.myriadclient.essentials.modules.player.AutoReconnect;
import dev.myriadclient.essentials.modules.player.InventoryTweaks;
import dev.myriadclient.essentials.modules.player.MiddleClick;
import dev.myriadclient.essentials.modules.player.Replenish;
import dev.myriadclient.essentials.modules.player.ServerSpoof;
import dev.myriadclient.essentials.modules.render.BlockESP;
import dev.myriadclient.essentials.modules.render.BlockHighlight;
import dev.myriadclient.essentials.modules.render.CameraTweaks;
import dev.myriadclient.essentials.modules.render.Chat;
import dev.myriadclient.essentials.modules.render.EntityESP;
import dev.myriadclient.essentials.modules.render.ExtraTab;
import dev.myriadclient.essentials.modules.render.FreeLook;
import dev.myriadclient.essentials.modules.render.Freecam;
import dev.myriadclient.essentials.modules.render.FullBright;
import dev.myriadclient.essentials.modules.render.Nametags;
import dev.myriadclient.essentials.modules.render.NoRender;
import dev.myriadclient.essentials.modules.render.Notifier;
import dev.myriadclient.essentials.modules.render.StorageESP;
import dev.myriadclient.essentials.modules.render.TimeOfDay;
import dev.myriadclient.essentials.modules.render.Tooltips;
import dev.myriadclient.essentials.modules.render.Tracers;
import dev.myriadclient.essentials.modules.render.ViewModel;
import dev.myriadclient.essentials.modules.render.Zoom;
import dev.myriadclient.essentials.modules.world.BaritoneSettings;
import dev.myriadclient.essentials.modules.world.Nuker;
import dev.myriadclient.essentials.modules.world.PacketMine;
import dev.myriadclient.essentials.modules.world.PlacementTweaks;
import dev.myriadclient.essentials.modules.world.Reach;
import dev.myriadclient.essentials.modules.world.Scaffold;
import dev.myriadclient.essentials.modules.world.highway.HighwayBuilder;
import dev.myriadclient.essentials.modules.world.WallInteract;
import dev.myriadclient.essentials.util.ContainersCommand;
import dev.myriadclient.essentials.util.HiddenPosListSetting;
import dev.myriadclient.essentials.util.HiddenPosSetting;
import dev.myriadclient.essentials.util.NamedChoiceSetting;
import dev.myriadclient.essentials.util.PearlOwners;
import dev.myriadclient.essentials.util.VillagerTrades;
import net.fabricmc.loader.api.FabricLoader;

import java.util.List;

import static dev.myriadclient.api.ui.PanelType.Anchor.BOTTOM_LEFT;
import static dev.myriadclient.api.ui.PanelType.Anchor.TOP;
import static dev.myriadclient.api.ui.PanelType.Anchor.TOP_LEFT;
import static dev.myriadclient.api.ui.PanelType.Anchor.TOP_RIGHT;

/**
 * The stock module set. It is an ordinary Myriad addon: it uses nothing but the public API, so removing this jar
 * leaves Myriad fully working with no modules.
 */
public final class Essentials implements MyriadAddon {
	@Override
	public void initialize(AddonContext ctx) {
		PearlOwners.load(ctx.storage());
		VillagerTrades.load(ctx.storage());
		NamedChoiceSetting.register(ctx.settingWidgets());
		HiddenPosSetting.register(ctx.settingWidgets());
		HiddenPosListSetting.register(ctx.settingWidgets());
		BackgroundEffects.register();
		// Modules the ready-made control panels below combine.
		ElytraTweaks elytraTweaks = new ElytraTweaks();
		RotationLock rotationLock = new RotationLock();
		ElytraFly elytraFly = new ElytraFly();
		AutoEat autoEat = new AutoEat();

		// The menu's windows, one per tag, each module in the window of its tag.
		ModuleGroup combat = ctx.registerGroup("Combat", Icons.CROSSHAIRS);
		ModuleGroup movement = ctx.registerGroup("Movement", Icons.PLANE);
		ModuleGroup world = ctx.registerGroup("World", Icons.CUBES);
		ModuleGroup player = ctx.registerGroup("Player", Icons.ARCHIVE);
		ModuleGroup render = ctx.registerGroup("Render", Icons.EYE);
		ModuleGroup automation = ctx.registerGroup("Automation", Icons.COGS);

		// Building blocks other modules use (and control panels combine with them). They register first, so they exist
		// when Elytra Fly and Auto Armor hand them settings those modules saved for them in older configs.
		ctx.registerModules(movement, elytraTweaks, rotationLock);
		ctx.registerModules(combat, new KillAura(), new Offhand(), new AutoArmor(), new Velocity(), new AutoDisconnect());
		ctx.registerModules(movement, elytraFly, new RocketBoost(), new InventoryMove(), new NoSlow());
		ctx.registerModules(world, new Scaffold(), new PlacementTweaks(), new PacketMine(), new Nuker(), new Reach(), new WallInteract(), new HighwayBuilder());
		ctx.registerModules(player, new InventoryTweaks(), new Replenish(), new MiddleClick(), new AutoReconnect(), new ServerSpoof());
		ctx.registerModules(render, new EntityESP(), new Tracers(), new Nametags(), new StorageESP(), new BlockESP(), new BlockHighlight(), new FullBright(),
			new NoRender(), new TimeOfDay(), new ViewModel(), new Zoom(), new CameraTweaks(), new FreeLook(), new Freecam(), new Tooltips(), new Chat(), new Notifier(), new ExtraTab());
		ctx.registerModules(automation, autoEat, new AutoTool(), new AutoWalk(), new AntiAfk(), new AutoMend(), new AutoSort(), new AutoRename(),
			new AutoCraft(), new VillagerRoller(), new AutoTrader(), new AutoFarmer(), new JunkDropper(), new Printer(), new AutoPortal());
		// Baritone's settings, made from Baritone's own list, with its path and goal drawn: only when it's installed.
		List<Baritone.SettingInfo> baritone = Baritone.settings();
		if (!baritone.isEmpty()) ctx.registerModule(world, new BaritoneSettings(baritone));

		// Ready-made control panels: one bind turns the set on, Elytra Fly flying the type given while it's on.
		ctx.registerControlPanel(ControlPreset.builder("Highway")
			.module(elytraFly, m -> m.set(elytraFly.type, ElytraFly.RECAST))
			.module(elytraTweaks)
			.module(autoEat)
			.build());
		ctx.registerControlPanel(ControlPreset.builder("Cruise")
			.module(elytraFly, m -> m.set(elytraFly.type, ElytraFly.ALTITUDE))
			.module(elytraTweaks)
			.module(rotationLock)
			.module(autoEat)
			.build());

		// Inputs and outputs (Auto Craft, Auto Trader) from chat, macros and wheels.
		ctx.registerCommand(new ContainersCommand());

		// Acceptance runs for the builders, Auto Sort and Auto Mend, in a dev client's singleplayer world.
		if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
			ctx.registerCommand(new InvTest());
			ctx.registerCommand(new PortalTest());
			if (FabricLoader.getInstance().isModLoaded("litematica")) {
				ctx.registerCommand(new PrintTest());
				ctx.registerCommand(new PrintScene());
			}
		}

		// HUD elements. The ones with a position are placed on a fresh install; the rest are added from the HUD workspace.
		ctx.registerHud("Watermark", "", WatermarkPanel::new, TOP_LEFT, 0, 0);
		ctx.registerHud("Module List", "", ModuleListPanel::new, TOP_RIGHT, 0, 0);
		ctx.registerHud("Looking At", "", LookingAtPanel::new, TOP, 0, 6);
		ctx.registerHud("Coordinates", "", CoordinatesPanel::new, BOTTOM_LEFT, 0, 0);
		// Gear's id is myriad-essentials:armor, the id saved HUDs know it by.
		ctx.registerPanel(PanelType.builder(ctx.id("armor"), "Gear").icon("").factory(GearPanel::new).hud().build());
		ctx.registerHud("Biome", "", BiomePanel::new);
		ctx.registerHud("Binds", "", BindsPanel::new);
		ctx.registerHud("Chest Count", "", ChestCountPanel::new);
		ctx.registerHud("Direction", "", DirectionPanel::new);
		ctx.registerHud("Effects", "", EffectsPanel::new);
		ctx.registerHud("FPS", "", FpsPanel::new);
		ctx.registerHud("HP", "", HealthPanel::new);
		ctx.registerHud("Ping", "", PingPanel::new);
		ctx.registerHud("Player Count", "", PlayerCountPanel::new);
		ctx.registerHud("RAM", "", RamPanel::new);
		ctx.registerHud("Speed", "", SpeedPanel::new);
		ctx.registerHud("Totems", "", TotemsPanel::new);
		ctx.registerHud("TPS", "", TpsPanel::new);
	}
}
