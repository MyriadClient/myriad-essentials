package dev.myriadclient.essentials.modules.render;

import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.CameraEvent;
import dev.myriadclient.api.event.events.MouseLookEvent;
import dev.myriadclient.api.event.events.MouseScrollEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.event.events.WorldEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.EnumSetting;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;

/**
 * Look around without turning: the camera orbits the middle of your player in third person while your player keeps
 * facing (and moving) the same way. The scroll wheel moves the camera nearer or further. Works well as a hold bind.
 */
public class FreeLook extends Module {
	public enum View {
		BEHIND, FRONT
	}

	/** Vanilla's third-person distance, where each use starts. */
	private static final float START_DISTANCE = 4;

	private final EnumSetting<View> view = sgGeneral.oneOf("View", View.BEHIND).description("Which third-person view to use.").build();
	private final BoolSetting snapBack = sgGeneral.bool("Snap Back").description("Return to your previous perspective when turned off.").defaultValue(true).build();

	private float yaw, pitch;
	private CameraType previous;
	/** Whether yaw, pitch and the camera are taken from the player of this world (not yet when turned on outside one). */
	private boolean anchored;
	/** Where scrolling has put the camera, always through blocks (nothing shortens it); applied by CameraMixin. */
	final CameraDistance camera = new CameraDistance(START_DISTANCE, () -> true);

	public FreeLook() {
		super(Tags.RENDER, "Free Look", "Orbits the camera without turning your player; scroll to move it nearer or further.");
		conflictsWith(Freecam.class);
	}

	@Override
	protected void onEnable() {
		camera.reset(START_DISTANCE);
		anchored = false;
		anchor();
	}

	/** Starts from where the player looks, in third person. Waits for a world when turned on outside one. */
	private void anchor() {
		if (anchored || !inGame()) return;
		anchored = true;
		yaw = mc.player.getYRot();
		pitch = mc.player.getXRot();
		previous = mc.options.getCameraType();
		mc.options.setCameraType(view.get() == View.FRONT ? CameraType.THIRD_PERSON_FRONT : CameraType.THIRD_PERSON_BACK);
	}

	/** Gives the camera back; on the next world it starts again from that player. */
	private void release() {
		if (anchored && snapBack.get() && previous != null) mc.options.setCameraType(previous);
		previous = null;
		anchored = false;
	}

	@Override
	protected void onDisable() {
		release();
	}

	@Subscribe
	private void onTick(TickEvent.Pre e) {
		anchor();
	}

	/** Leaving a world (disconnecting) gives the camera back, so the next world doesn't start from this one's look. */
	@Subscribe
	private void onLeave(WorldEvent.Leave e) {
		release();
	}

	@Subscribe
	private void onMouse(MouseLookEvent e) {
		if (!anchored) return;
		e.cancel();
		yaw += (float) (e.deltaX() * 0.15);
		pitch = Mth.clamp(pitch + (float) (e.deltaY() * 0.15), -90, 90);
	}

	/** The wheel moves the camera instead of changing the hotbar slot. */
	@Subscribe
	private void onScroll(MouseScrollEvent e) {
		if (mc.gui.screen() != null || e.vertical() == 0) return;
		camera.scroll(e.vertical());
		e.cancel();
	}

	@Subscribe
	private void onCamera(CameraEvent.Rotation e) {
		if (!anchored) return;
		// Front view looks back at the player, so flip the orbit.
		e.yaw = view.get() == View.FRONT ? yaw + 180 : yaw;
		e.pitch = view.get() == View.FRONT ? -pitch : pitch;
	}

	/** Orbit the middle of the player rather than its eyes, so looking straight up or down circles the whole body. */
	@Subscribe
	private void onPosition(CameraEvent.Position e) {
		if (!inGame() || mc.getCameraEntity() != mc.player || mc.options.getCameraType().isFirstPerson()) return;
		e.y = Mth.lerp(e.tickDelta(), mc.player.yo, mc.player.getY()) + mc.player.getBbHeight() * 0.5;
	}
}
