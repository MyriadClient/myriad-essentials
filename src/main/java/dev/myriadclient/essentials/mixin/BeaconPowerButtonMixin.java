package dev.myriadclient.essentials.mixin;

import dev.myriadclient.essentials.modules.player.InventoryTweaks;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Inventory Tweaks' Better Beacons: a beacon's primary powers can all be picked at any pyramid level, where Minecraft
 * enables each only from the level it belongs to. Secondaries (and the primary again for level II) are left as they are.
 * Core's themed beacon screen redraws these same buttons, so it follows.
 */
@Mixin(targets = "net.minecraft.client.gui.screens.inventory.BeaconScreen$BeaconPowerButton")
public abstract class BeaconPowerButtonMixin {
	@Shadow
	@Final
	private boolean isPrimary;

	@Inject(method = "updateStatus", at = @At("TAIL"))
	private void essentials$anyPrimary(int levels, CallbackInfo ci) {
		// No pyramid, no beam: nothing to pay for.
		if (isPrimary && levels > 0 && InventoryTweaks.allPrimaryPowers()) ((AbstractWidget) (Object) this).active = true;
	}
}
