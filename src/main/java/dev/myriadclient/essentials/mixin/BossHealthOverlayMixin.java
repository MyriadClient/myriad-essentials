package dev.myriadclient.essentials.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.myriadclient.essentials.modules.render.BossBarStack;
import dev.myriadclient.essentials.modules.render.NoRender;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/** No Render's Boss Bar: hidden, or stacked (bars that look the same drawn once, with a count after the name). */
@Mixin(BossHealthOverlay.class)
public abstract class BossHealthOverlayMixin {
	/** This frame's stacked bars: how many each drawn one stands for. Empty unless stacking. */
	@Unique
	private final Map<LerpingBossEvent, Integer> essentials$counts = new IdentityHashMap<>();

	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void essentials$bossBar(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (NoRender.bossBars() == NoRender.BossBars.HIDE) ci.cancel();
	}

	/** The bars drawn: with Stack, one of each set that looks the same (see BossBarStack). */
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/Map;values()Ljava/util/Collection;"))
	private Collection<LerpingBossEvent> essentials$stack(Map<UUID, LerpingBossEvent> events, Operation<Collection<LerpingBossEvent>> original) {
		Collection<LerpingBossEvent> bars = original.call(events);
		essentials$counts.clear();
		return bars.size() > 1 && NoRender.bossBars() == NoRender.BossBars.STACK ? BossBarStack.stack(bars, essentials$counts) : bars;
	}

	/** A stacked bar's name with its count: "Wither x2". */
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/components/LerpingBossEvent;getName()Lnet/minecraft/network/chat/Component;"))
	private Component essentials$count(LerpingBossEvent event, Operation<Component> original) {
		Component name = original.call(event);
		Integer count = essentials$counts.get(event);
		return count == null ? name : name.copy().append(" x" + count);
	}
}
