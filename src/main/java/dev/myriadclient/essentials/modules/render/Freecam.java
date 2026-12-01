package dev.myriadclient.essentials.modules.render;

import dev.myriadclient.api.event.Subscribe;
import dev.myriadclient.api.event.events.CameraEvent;
import dev.myriadclient.api.event.events.MouseLookEvent;
import dev.myriadclient.api.event.events.MouseScrollEvent;
import dev.myriadclient.api.event.events.MovementPacketsEvent;
import dev.myriadclient.api.event.events.PlayerViewEvent;
import dev.myriadclient.api.event.events.TickEvent;
import dev.myriadclient.api.event.events.WorldEvent;
import dev.myriadclient.api.module.Module;
import dev.myriadclient.api.module.Tags;
import dev.myriadclient.api.setting.BoolSetting;
import dev.myriadclient.api.setting.DoubleSetting;
import dev.myriadclient.api.util.MathUtil;
import net.minecraft.client.CameraType;
import net.minecraft.client.Options;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * Fly the camera around while your player stays put. Movement keys move the camera, Space/Shift go up/down. The view
 * stays first person (third person pushed it back from the camera), a player who was sneaking keeps sneaking, and it
 * turns off on death, a dimension change or a respawn (optionally when you're hurt). With Interaction, the crosshair
 * targets from the camera; with Rotate, your player turns to face what it targets.
 */
public class Freecam extends Module {
	private final DoubleSetting speed = sgGeneral.decimal("Speed").description("Blocks per tick.").defaultValue(1.0).range(0.1, 10).decimals(1).build();
	private final DoubleSetting verticalSpeed = sgGeneral.decimal("Vertical Speed").description("Blocks per tick going up and down.").defaultValue(1.0).range(0.1, 10).decimals(1).build();
	private final BoolSetting scrollSpeed = sgGeneral.bool("Scroll Speed").description("Scroll to change speed while flying.").defaultValue(true).build();
	private final BoolSetting interaction = sgGeneral.bool("Interaction").description("Break, place and target from the camera's position. The "
		+ "server still judges reach from your player: what's out of its reach is refused (and flagged on 2b2t).").defaultValue(true).build();
	private final BoolSetting rotate = sgGeneral.bool("Rotate").description("Turn your real player to face what the crosshair targets (where the "
		+ "camera looks, when it targets nothing), so its clicks look right to the server.").build();
	private final BoolSetting offWhenHurt = sgGeneral.bool("Off When Hurt").description("Turn off, and say so, when you take damage.").build();

	private Vec3 position, lastPosition;
	private float yaw, pitch;
	private boolean savedCulling;
	/** The view to go back to, whether the player was sneaking, and the world and player it started in. */
	private @Nullable CameraType savedView;
	private boolean sneaking;
	private @Nullable Object startLevel, startPlayer;
	private float lastHealth;

	public Freecam() {
		super(Tags.RENDER, "Freecam", "Detaches the camera so you can fly it around.");
		// Both take the camera over: on together, each fights the other for it.
		conflictsWith(FreeLook.class);
	}

	@Override
	protected void onEnable() {
		if (!inGame()) {
			disable();
			return;
		}
		position = lastPosition = mc.gameRenderer.mainCamera().position();
		yaw = mc.player.getYRot();
		pitch = mc.player.getXRot();
		// Third person pushes the view back from where the camera is: first person while flying, put back after.
		savedView = mc.options.getCameraType();
		mc.options.setCameraType(CameraType.FIRST_PERSON);
		sneaking = mc.player.isShiftKeyDown();
		startLevel = mc.level;
		startPlayer = mc.player;
		lastHealth = mc.player.getHealth() + mc.player.getAbsorptionAmount();
		mc.player.input = new CameraInput(mc.options);
		// Occlusion culling is computed from the player's chunk; turn it off so terrain around the camera shows.
		savedCulling = mc.smartCull;
		mc.smartCull = false;
		if (mc.levelRenderer != null) mc.levelRenderer.sectionOcclusionGraph().invalidate();
	}

	@Override
	protected void onDisable() {
		if (mc.player != null) mc.player.input = new KeyboardInput(mc.options);
		if (savedView != null) mc.options.setCameraType(savedView);
		savedView = null;
		startLevel = startPlayer = null;
		mc.smartCull = savedCulling;
		if (mc.levelRenderer != null) mc.levelRenderer.sectionOcclusionGraph().invalidate();
		position = lastPosition = null;
	}

	@Subscribe
	private void onLeave(WorldEvent.Leave e) {
		disable();
	}

	@Subscribe
	private void onTick(TickEvent.Pre e) {
		// A new world (a dimension change, a respawn): the camera's place means nothing there.
		if (!inGame() || mc.player.isDeadOrDying() || mc.level != startLevel || mc.player != startPlayer) {
			disable();
			return;
		}
		float hp = mc.player.getHealth() + mc.player.getAbsorptionAmount();
		if (offWhenHurt.get() && hp < lastHealth - 0.01f) {
			warn("Turned off: you took damage.");
			disable();
			return;
		}
		lastHealth = hp;
		if (!mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(CameraType.FIRST_PERSON);
		if (!(mc.player.input instanceof CameraInput)) mc.player.input = new CameraInput(mc.options);
		if (rotate.get()) {
			float[] look = playerLook();
			mc.player.setYRot(look[0]);
			mc.player.setXRot(look[1]);
		}
	}

	@Subscribe
	private void onMovement(MovementPacketsEvent e) {
		if (rotate.get()) {
			float[] look = playerLook();
			e.yaw = look[0];
			e.pitch = look[1];
		}
	}

	/**
	 * Where Rotate turns your player: at what the crosshair targets, from your player's own eyes (the server checks a
	 * click against those); where the camera looks when it targets nothing.
	 */
	private float[] playerLook() {
		HitResult hit = mc.hitResult;
		if (interaction.get() && hit != null && hit.getType() != HitResult.Type.MISS) return MathUtil.anglesTo(mc.player.getEyePosition(), hit.getLocation());
		return new float[]{yaw, pitch};
	}

	@Subscribe
	private void onScroll(MouseScrollEvent e) {
		if (!scrollSpeed.get() || mc.gui.screen() != null) return;
		double k = e.vertical() > 0 ? 1.15 : 1 / 1.15;
		speed.set(Math.clamp(speed.get() * k, 0.1, 10));
		verticalSpeed.set(Math.clamp(verticalSpeed.get() * k, 0.1, 10));
		e.cancel();
	}

	@Override
	public String hudInfo() {
		return String.format(Locale.ROOT, "%.1f", speed.get());
	}

	@Subscribe
	private void onMouse(MouseLookEvent e) {
		e.cancel();
		yaw += (float) (e.deltaX() * 0.15);
		pitch = Mth.clamp(pitch + (float) (e.deltaY() * 0.15), -90, 90);
	}

	@Subscribe
	private void onCameraPosition(CameraEvent.Position e) {
		if (position == null) return;
		Vec3 p = lastPosition.lerp(position, e.tickDelta());
		e.x = p.x;
		e.y = p.y;
		e.z = p.z;
	}

	@Subscribe
	private void onCameraRotation(CameraEvent.Rotation e) {
		e.yaw = yaw;
		e.pitch = pitch;
	}

	@Subscribe
	private void onDetached(CameraEvent.Detached e) {
		e.renderSelf = true;
	}

	@Subscribe
	private void onHand(CameraEvent.Hand e) {
		e.cancel();
	}

	@Subscribe
	private void onEyes(PlayerViewEvent.Eyes e) {
		if (interaction.get() && position != null) e.value = lastPosition.lerp(position, e.tickDelta());
	}

	@Subscribe
	private void onLook(PlayerViewEvent.Look e) {
		if (interaction.get()) e.value = Vec3.directionFromRotation(pitch, yaw);
	}

	/** Replaces the player's input: keys move the camera, the player gets no movement. */
	private final class CameraInput extends KeyboardInput {
		private final Options options;

		CameraInput(Options options) {
			super(options);
			this.options = options;
		}

		@Override
		public void tick() {
			// Still sneaking if you were: standing up would show your name through walls, or slide you off an edge.
			keyPresses = sneaking ? new Input(false, false, false, false, false, true, false) : Input.EMPTY;
			moveVector = Vec2.ZERO;
			if (position == null) return;
			float forward = axis(options.keyUp.isDown(), options.keyDown.isDown());
			float strafe = axis(options.keyLeft.isDown(), options.keyRight.isDown());
			if (forward != 0 && strafe != 0) {
				forward *= (float) Math.sin(Math.PI / 4);
				strafe *= (float) Math.cos(Math.PI / 4);
			}
			double s = speed.get();
			double rad = Math.toRadians(yaw);
			double dx = (forward * -Math.sin(rad) + strafe * Math.cos(rad)) * s;
			double dz = (forward * Math.cos(rad) + strafe * Math.sin(rad)) * s;
			double v = verticalSpeed.get();
			double dy = options.keyJump.isDown() ? v : options.keyShift.isDown() ? -v : 0;
			lastPosition = position;
			position = position.add(dx, dy, dz);
		}

		private static float axis(boolean positive, boolean negative) {
			return positive == negative ? 0 : positive ? 1 : -1;
		}
	}
}
