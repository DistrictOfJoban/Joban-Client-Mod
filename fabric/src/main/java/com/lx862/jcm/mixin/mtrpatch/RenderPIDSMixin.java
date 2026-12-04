package com.lx862.jcm.mixin.mtrpatch;

import com.lx862.jcm.mod.render.text.BatchedTextRenderer;
import org.mtr.core.operation.ArrivalResponse;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.Vector3d;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.render.RenderPIDS;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RenderPIDS.class, remap = false)
public class RenderPIDSMixin {
    @Inject(method = "render(Lorg/mtr/mod/block/BlockPIDSBase$BlockEntityBase;Lorg/mtr/mapping/holder/BlockPos;Lorg/mtr/mapping/holder/Direction;Lorg/mtr/libraries/it/unimi/dsi/fastutil/objects/ObjectArrayList;Lorg/mtr/mapping/mapper/GraphicsHolder;Lorg/mtr/mapping/holder/Vector3d;)V", at = @At("HEAD"))
    private void jsblock$startBatchTextRendering(@Coerce Object entity, BlockPos blockPos, Direction facing, ObjectArrayList<ArrivalResponse> arrivalResponseList, GraphicsHolder graphicsHolder, Vector3d offset, CallbackInfo ci) {
        BatchedTextRenderer.beginBatch(graphicsHolder);
    }

    @Inject(method = "render(Lorg/mtr/mod/block/BlockPIDSBase$BlockEntityBase;Lorg/mtr/mapping/holder/BlockPos;Lorg/mtr/mapping/holder/Direction;Lorg/mtr/libraries/it/unimi/dsi/fastutil/objects/ObjectArrayList;Lorg/mtr/mapping/mapper/GraphicsHolder;Lorg/mtr/mapping/holder/Vector3d;)V", at = @At("TAIL"))
    private void jsblock$endBatchTextRendering(@Coerce Object entity, BlockPos blockPos, Direction facing, ObjectArrayList<ArrivalResponse> arrivalResponseList, GraphicsHolder graphicsHolder, Vector3d offset, CallbackInfo ci) {
        BatchedTextRenderer.endBatch();
    }

    @Inject(method = "renderText(Lorg/mtr/mapping/mapper/GraphicsHolder;Ljava/lang/String;III)V", at = @At("HEAD"), cancellable = true)
    private void jsblock$batchedTextRendering(GraphicsHolder graphicsHolder, String text, int x, int y, int color, CallbackInfo ci) {
        if(BatchedTextRenderer.batchable()) {
            BatchedTextRenderer.drawText(text, x, y, color, false, GraphicsHolder.getDefaultLight());
            ci.cancel();
        }
    }
}
