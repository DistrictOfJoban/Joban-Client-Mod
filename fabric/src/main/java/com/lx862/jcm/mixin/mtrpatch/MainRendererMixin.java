package com.lx862.jcm.mixin.mtrpatch;

import com.lx862.jcm.mod.extra.JCMPatchForMTR;
import org.mtr.mapping.holder.Vector3d;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.render.MainRenderer;
import org.mtr.mod.render.QueuedRenderLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BiConsumer;

@Mixin(value = MainRenderer.class, remap = false, priority = 1100)
public class MainRendererMixin {
    @Inject(method = "render(Lorg/mtr/mapping/mapper/GraphicsHolder;Lorg/mtr/mapping/holder/Vector3d;)V", at = @At("HEAD"))
    private static void jsblock$updateRenderingShadow(GraphicsHolder graphicsHolder, Vector3d offset, CallbackInfo ci) {
        JCMPatchForMTR.updateRenderingShadow();
    }

    @Inject(method = "scheduleRender(Lorg/mtr/mod/render/QueuedRenderLayer;Ljava/util/function/BiConsumer;)V", at = @At("HEAD"), cancellable = true)
    private static void jsblock$skipEmptyIdentifier(QueuedRenderLayer queuedRenderLayer, BiConsumer<GraphicsHolder, Vector3d> callback, CallbackInfo ci) {
        MainRenderer.scheduleRender(JCMPatchForMTR.EMPTY_ID, false, queuedRenderLayer, callback);
        ci.cancel();
    }
}
