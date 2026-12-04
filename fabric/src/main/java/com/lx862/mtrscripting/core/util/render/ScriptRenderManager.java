package com.lx862.mtrscripting.core.util.render;

import com.lx862.jcm.mod.render.text.BatchedTextRenderer;
import com.lx862.jcm.mod.scripting.pids.TextWrapper;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.annotation.ValueNullable;
import com.lx862.mtrscripting.core.util.Matrices;
import com.lx862.mtrscripting.core.util.model.DynamicModelHolderJS;
import com.lx862.mtrscripting.core.util.model.ModelJS;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.World;
import org.mtr.mod.render.MainRenderer;
import org.mtr.mod.render.QueuedRenderLayer;
import org.mtr.mod.render.StoredMatrixTransformations;

import java.util.ArrayList;
import java.util.List;

public class ScriptRenderManager {
    private final List<RenderDrawCall<?>> drawCalls;

    @ApiInternal
    public ScriptRenderManager() {
        this.drawCalls = new ArrayList<>();
    }

    @ApiInternal
    protected ScriptRenderManager(List<RenderDrawCall<?>> drawCalls) {
        this.drawCalls = new ArrayList<>();
        this.drawCalls.addAll(drawCalls);
    }

    public void drawModel(DynamicModelHolderJS modelHolder, @ValueNullable Matrices matrices) {
        draw(new DynamicModelDrawCall().modelHolder(modelHolder).matrices(matrices));
    }

    public void drawModel(ModelJS model, @ValueNullable Matrices matrices, int lightCoord) {
        draw(new ModelDrawCall().modelObject(model).matrices(matrices).light(lightCoord));
    }

    public void drawModel(ModelJS model, @ValueNullable Matrices matrices) {
        draw(new ModelDrawCall().modelObject(model).matrices(matrices));
    }

    public void draw(RenderDrawCall<?> drawCall) {
        drawCall.validate();
        this.drawCalls.add(drawCall);
    }

    @Deprecated
    public void queue(RenderDrawCall<?> drawCall) {
        this.draw(drawCall);
    }

    @ApiInternal
    public void invoke(World world, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        List<RenderDrawCall<?>> drawCalls = new ArrayList<>(this.drawCalls);
        List<RenderDrawCall<?>> batchedDrawCalls = new ArrayList<>();

        for(RenderDrawCall<?> drawCall : drawCalls) {
            if(drawCall instanceof TextWrapper) {
                TextWrapper textWrapper = (TextWrapper) drawCall;
                if(textWrapper.getQueuedRenderType() == QueuedRenderLayer.TEXT) {
                    batchedDrawCalls.add(textWrapper);
                    continue;
                }
            }

            StoredMatrixTransformations transform = storedMatrixTransformations.copy();
            drawCall.setupTransform(world, transform, facing, light);
            drawCall.enqueue(world, transform, facing, light);
        }

        /* Batched: Text */
        if(!batchedDrawCalls.isEmpty()) {
            MainRenderer.scheduleRender(QueuedRenderLayer.TEXT, ((graphicsHolder, offset) -> {
                BatchedTextRenderer.beginBatch(graphicsHolder);
                for(RenderDrawCall<?> drawCall : batchedDrawCalls) {
                    StoredMatrixTransformations transform = storedMatrixTransformations.copy();
                    graphicsHolder.push();
                    drawCall.setupTransform(world, transform, facing, light);
                    drawCall.run(world, graphicsHolder, offset, transform, facing, light);
                    graphicsHolder.pop();
                }
                BatchedTextRenderer.endBatch();
            }));
        }
    }

    @ApiInternal
    public ScriptRenderManager copy() {
        return new ScriptRenderManager(this.drawCalls);
    }

    @ApiInternal
    public void reset() {
        this.drawCalls.clear();
    }
}
