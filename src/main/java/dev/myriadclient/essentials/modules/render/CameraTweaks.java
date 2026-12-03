package dev.myriadclient.essentials.modules.render;

import dev.myriadclient.api.Myriad;
import dev.myriadclient.api.event.Priority;
import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.MouseScrollEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Modules;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.DoubleSetting;
import net.minecraft.client.CameraType;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * The third-person camera, behind or in front: how far back it sits, and whether it goes through blocks instead of
 * being pulled in front of them. Holding the Mod key in third person, the scroll wheel moves it nearer or further; it
 * goes back to Distance when the module is turned on and at every change of view. While Free Look is on, its camera
 * wins. Applied by this addon's CameraMixin.
 */
public class CameraTweaks extends Module {
	private final DoubleSetting distance = sgGeneral.decimal("Distance").description("How far back the third-person camera sits, in blocks; 4 is vanilla.")
		.defaultValue(4).range(CameraDistance.MIN, CameraDistance.MAX).decimals(1).build();
	private final BoolSetting clip = sgGeneral.bool("Clip").description("Let the camera through blocks instead of pulling it in front of them.").defaultValue(true).build();

	/** Where the camera is: Distance, or nearer or further from it by scrolling. */
	private final CameraDistance camera = new CameraDistance(distance.getFloat(), clip::get);
	/** The view at the last check, to bring the camera back to Distance when it changes; null until the first check. */
	private @Nullable CameraType view;

	public CameraTweaks() {
		super(Tags.RENDER, "Camera Tweaks", "Sets the third-person camera's distance and lets it through blocks; Mod + scroll moves it.");
		// Moving the slider moves the camera with it.
		distance.onChanged(v -> camera.easeTo(v.floatValue()));
	}

	@Override
	public String hudInfo() {
		return String.format(Locale.ROOT, "%.1f", camera.target());
	}

	@Override
	protected void onEnable() {
		camera.reset(distance.getFloat());
		view = null;
	}

	@Subscribe
	private void onTick(TickEvent.Post e) {
		checkView();
	}

	/** A change of view (F5, or a module's) brings the camera back to Distance. */
	private void checkView() {
		CameraType now = mc.options.getCameraType();
		if (view != null && now != view) camera.reset(distance.getFloat());
		view = now;
	}

	/**
	 * Its distance, for CameraMixin through {@link CameraDistance#current()}. Checks the view first, as each frame asks:
	 * one changed between ticks (a bind turning Free Look off, say) would otherwise show the old distance until the tick
	 * ends.
	 */
	CameraDistance camera() {
		checkView();
		return camera;
	}

	/**
	 * With the Mod key held in third person, the wheel moves the camera instead of changing the hotbar slot. Ahead of
	 * Zoom's scrolling, since holding the Mod key says the wheel is for the camera; Free Look's own scrolling takes it
	 * while that's on.
	 */
	@Subscribe(priority = Priority.HIGH)
	private void onScroll(MouseScrollEvent e) {
		if (e.vertical() == 0 || mc.gui.screen() != null || mc.options.getCameraType().isFirstPerson() || Modules.isActive(FreeLook.class)
			|| !Myriad.ui().theme().modKey.get().isDown()) return;
		camera().scroll(e.vertical());
		e.cancel();
	}
}
