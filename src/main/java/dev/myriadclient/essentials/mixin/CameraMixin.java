package dev.myriadclient.essentials.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.myriadclient.essentials.modules.render.CameraDistance;
import dev.myriadclient.essentials.modules.render.Zoom;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Camera.class)
public abstract class CameraMixin {
	@ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
	private float essentials$zoom(float fov) {
		return Zoom.apply(fov);
	}

	@Shadow
	private boolean detached;

	@Shadow
	private float getMaxZoom(float cameraDist) {
		throw new AssertionError();
	}

	/** Vanilla's distance gives way to Free Look's or Camera Tweaks' below: skip its block traces (eight a frame). */
	@WrapOperation(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
	private float essentials$skipVanillaDistance(Camera camera, float distance, Operation<Float> original) {
		return CameraDistance.current() != null ? distance : original.call(camera, distance);
	}

	/**
	 * Free Look's or Camera Tweaks' scroll distance ({@link CameraDistance#current()}), through blocks unless Camera
	 * Tweaks' Clip is off: vanilla's shortening pulled the camera in at every block near you (looking around while you
	 * bounce or fly low, it kept running into them). Set on the move that backs the camera off rather than on its
	 * distance, so another client that sets that move's distance (Boze does) can't undo it.
	 */
	@WrapOperation(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;move(FFF)V"))
	private void essentials$cameraDistance(Camera camera, float forwards, float up, float right, Operation<Void> original) {
		CameraDistance d = detached ? CameraDistance.current() : null;
		if (d != null) forwards = -(d.clips() ? d.get() : getMaxZoom(d.get()));
		original.call(camera, forwards, up, right);
	}
}
