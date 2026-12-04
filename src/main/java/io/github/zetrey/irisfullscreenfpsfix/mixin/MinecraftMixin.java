package io.github.zetrey.irisfullscreenfpsfix.mixin;

import io.github.zetrey.irisfullscreenfpsfix.IrisFullscreenFpsFix;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "resizeDisplay", at = @At("TAIL"))
	private void irisFullscreenFpsFix$afterResizeDisplay(CallbackInfo ci) {
		IrisFullscreenFpsFix.onDisplayResized();
	}
}
