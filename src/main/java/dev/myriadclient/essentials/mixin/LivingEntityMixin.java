package dev.myriadclient.essentials.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.myriadclient.essentials.modules.automation.JunkDropper;
import dev.myriadclient.essentials.modules.render.NoRender;
import dev.myriadclient.essentials.modules.render.ViewModel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** View Model: your swing speed. No Render: your own effect particles. Junk Dropper: no swing for its throws. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
	@ModifyReturnValue(method = "getModifiedSwingDuration", at = @At("RETURN"))
	private int essentials$swingSpeed(int ticks) {
		return (Object) this == Minecraft.getInstance().player ? ViewModel.swingDuration(ticks) : ticks;
	}

	@WrapWithCondition(method = "tickEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
	private boolean essentials$ownEffectParticles(Level level, ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {
		return (Object) this != Minecraft.getInstance().player || !NoRender.hides(n -> n.ownEffectParticles);
	}

	/** Junk Dropper: no swing of your hand for the items it throws (vanilla's throw swings client-side only, no packet). */
	@WrapOperation(method = "drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z"))
	private boolean essentials$quietThrow(LivingEntity self, InteractionHand hand, SwingAnimation animation, boolean sendToSwingingEntity,
		Operation<Boolean> original) {
		if (JunkDropper.throwing() && self == Minecraft.getInstance().player) return false;
		return original.call(self, hand, animation, sendToSwingingEntity);
	}
}
