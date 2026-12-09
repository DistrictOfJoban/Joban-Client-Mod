package com.lx862.jcm.mapping;

import com.lx862.jcm.mixin.mtrpatch.GraphicsHolderAccessorMixin;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Matrix4f;
import org.mtr.mapping.holder.MutableText;
import org.mtr.mapping.holder.OrderedText;
import org.mtr.mapping.mapper.GraphicsHolder;

public class BatchedTextRenderer {

    static boolean begin = false;
    static MatrixStack matrixStack;
    static VertexConsumerProvider.Immediate buildingBuffer;

    public static void beginBatch(GraphicsHolder graphicsHolder) {
        buildingBuffer = null;
        matrixStack = ((GraphicsHolderAccessorMixin)(Object)graphicsHolder).jsblock$getMatrixStack();
        begin = true;
    }

    public static void endBatch() {
        if(buildingBuffer != null) buildingBuffer.draw();
        begin = false;
    }

    public static boolean batchable() {
        return begin;
    }

    private static void createBuffer() {
        if(buildingBuffer == null) buildingBuffer = VertexConsumerProvider.immediate(Tessellator.getInstance().getBuffer());
    }

    public static void drawText(MutableText mutableText, int x, int y, int color, boolean shadow, int light) {
        if (matrixStack != null) {
            createBuffer();
            #if MC_VERSION >= "11903"
            MinecraftClient.getInstance().textRenderer.draw(mutableText.data, (float)x, (float)y, color, shadow, getPositionMatrix(matrixStack), buildingBuffer, TextRenderer.TextLayerType.NORMAL, 0, light);
            #else
            MinecraftClient.getInstance().textRenderer.draw(mutableText.data, (float)x, (float)y, color, shadow, getPositionMatrix(matrixStack), buildingBuffer, false, 0, light);
            #endif
        }
    }

    public static void drawText(OrderedText orderedText, int x, int y, int color, boolean shadow, int light) {
        if (matrixStack != null) {
            createBuffer();
            #if MC_VERSION >= "11903"
            MinecraftClient.getInstance().textRenderer.draw(orderedText.data, (float)x, (float)y, color, shadow, getPositionMatrix(matrixStack), buildingBuffer, TextRenderer.TextLayerType.NORMAL, 0, light);
            #else
            MinecraftClient.getInstance().textRenderer.draw(orderedText.data, (float)x, (float)y, color, shadow, getPositionMatrix(matrixStack), buildingBuffer, false, 0, light);
            #endif
        }

    }

    public static void drawText(String text, int x, int y, int color, boolean shadow, int light) {
        if (matrixStack != null) {
            createBuffer();
            #if MC_VERSION >= "11903"
            MinecraftClient.getInstance().textRenderer.draw(text, (float)x, (float)y, color, shadow, getPositionMatrix(matrixStack), buildingBuffer, TextRenderer.TextLayerType.NORMAL, 0, light);
            #else
            MinecraftClient.getInstance().textRenderer.draw(text, (float)x, (float)y, color, shadow, getPositionMatrix(matrixStack), buildingBuffer, false, 0, light);
            #endif
        }
    }

    private static Matrix4f getPositionMatrix(MatrixStack matrixStack) {
        #if MC_VERSION >= "11802"
            return matrixStack.peek().getPositionMatrix();
        #else
            return matrixStack.peek().getModel();
        #endif
    }
}
