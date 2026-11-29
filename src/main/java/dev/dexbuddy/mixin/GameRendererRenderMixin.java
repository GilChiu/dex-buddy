package dev.dexbuddy.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Before each frame: if the companion is filming and a video frame is due, the world is drawn once from
 * its eyes and grabbed, then the normal frame (from your eyes) is drawn over it. You keep your own view.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererRenderMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void dexbuddy$companionVideoFrame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        if (renderLevel) dev.dexbuddy.client.photo.ClipRecorder.companionFrame((GameRenderer) (Object) this, deltaTracker);
    }

    /**
     * Right after the world is fully drawn, before the HUD: grab a video frame. It has to be after renderLevel
     * returns, because shader mods like Iris draw the world into their own buffers and only copy the finished
     * picture to the screen at the very end of it. Grabbing any earlier gets an empty (black) screen.
     */
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V", shift = At.Shift.AFTER))
    private void dexbuddy$videoFrame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        dev.dexbuddy.client.photo.ClipRecorder.afterWorld();
    }
}
