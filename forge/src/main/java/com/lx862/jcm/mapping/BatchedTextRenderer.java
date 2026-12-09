package com.lx862.jcm.mapping;

import com.lx862.jcm.mixin.mtrpatch.GraphicsHolderAccessorMixin;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import org.mtr.mapping.holder.MutableText;
import org.mtr.mapping.holder.OrderedText;
import org.mtr.mapping.mapper.GraphicsHolder;

public class BatchedTextRenderer {

    static boolean begin = false;
    static PoseStack matrixStack;
    static MultiBufferSource.BufferSource buildingBuffer;

    public static void beginBatch(GraphicsHolder graphicsHolder) {
        buildingBuffer = null;
        matrixStack = ((GraphicsHolderAccessorMixin)(Object)graphicsHolder).jsblock$getMatrixStack();
        begin = true;
    }

    public static void endBatch() {
        if(buildingBuffer != null) buildingBuffer.endLastBatch();
        begin = false;
    }

    public static boolean batchable() {
        return begin;
    }

    private static void createBuffer() {
        if(buildingBuffer == null) buildingBuffer = MultiBufferSource.immediate(Tesselator.getInstance().getBuilder());
    }

    public static void drawText(MutableText mutableText, int x, int y, int color, boolean shadow, int light) {
        if (matrixStack != null) {
            createBuffer();
            #if MC_VERSION >= "11903"
            Minecraft.getInstance().font.drawInBatch(mutableText.data, (float)x, (float)y, color, shadow, matrixStack.last().pose(), buildingBuffer, Font.DisplayMode.NORMAL, 0, light);
            #else
            Minecraft.getInstance().font.drawInBatch(mutableText.data, (float)x, (float)y, color, shadow, matrixStack.last().pose(), buildingBuffer, false, 0, light);
            #endif
        }
    }

    public static void drawText(OrderedText orderedText, int x, int y, int color, boolean shadow, int light) {
        if (matrixStack != null) {
            createBuffer();
            #if MC_VERSION >= "11903"
            Minecraft.getInstance().font.drawInBatch(orderedText.data, (float)x, (float)y, color, shadow, matrixStack.last().pose(), buildingBuffer, Font.DisplayMode.NORMAL, 0, light);
            #else
            Minecraft.getInstance().font.drawInBatch(orderedText.data, (float)x, (float)y, color, shadow, matrixStack.last().pose(), buildingBuffer, false, 0, light);
            #endif
        }

    }

    public static void drawText(String text, int x, int y, int color, boolean shadow, int light) {
        if (matrixStack != null) {
            createBuffer();
            #if MC_VERSION >= "11903"
            Minecraft.getInstance().font.drawInBatch(text, (float)x, (float)y, color, shadow, matrixStack.last().pose(), buildingBuffer, Font.DisplayMode.NORMAL, 0, light);
            #else
            Minecraft.getInstance().font.drawInBatch(text, (float)x, (float)y, color, shadow, matrixStack.last().pose(), buildingBuffer, false, 0, light);
            #endif
        }
    }
}
