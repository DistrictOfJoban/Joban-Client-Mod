package com.lx862.jcm.mixin.mtrpatch;

import com.mojang.blaze3d.vertex.PoseStack;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = GraphicsHolder.class, remap = false)
public interface GraphicsHolderAccessorMixin {
    @Accessor("matrixStack")
    PoseStack jsblock$getMatrixStack();
}
