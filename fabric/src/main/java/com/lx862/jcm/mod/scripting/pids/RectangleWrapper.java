package com.lx862.jcm.mod.scripting.pids;

import com.lx862.jcm.mod.render.RenderHelper;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.holder.Vector3d;
import org.mtr.mapping.holder.World;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.render.MainRenderer;
import org.mtr.mod.render.QueuedRenderLayer;
import org.mtr.mod.render.StoredMatrixTransformations;

import static com.lx862.jcm.mod.render.RenderHelper.*;

public class RectangleWrapper extends PIDSDrawCall<RectangleWrapper> {
    protected static final Identifier WHITE_TEXTURE = new Identifier("mtr", "textures/block/white.png");
    protected int color;
    protected boolean naturalLight = false;
    protected QueuedRenderLayer renderType;

    protected RectangleWrapper() {
        super(20, 20);
        this.color = ARGB_WHITE;
        this.renderType = QueuedRenderLayer.LIGHT_2;
    }

    public static RectangleWrapper create() {
        return new RectangleWrapper();
    }

    public static RectangleWrapper create(String comment) {
        return create();
    }

    public RectangleWrapper color(int color) {
        this.color = color;
        return this;
    }

    public RectangleWrapper naturalLight() {
        this.naturalLight = true;
        return this;
    }

    public RectangleWrapper renderType(String renderType) {
        this.renderType = QueuedRenderLayer.valueOf(renderType);
        return this;
    }

    @Override
    public void validate() {
    }

    @Override
    public void enqueue(World world, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        MainRenderer.scheduleRender(WHITE_TEXTURE, false, this.renderType, (graphicsHolderNew, offset) -> {
            run(world, graphicsHolderNew, offset, storedMatrixTransformations, facing, light);
        });
    }

    @Override
    public void run(World world, GraphicsHolder graphicsHolder, Vector3d offset, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        //          graphicsHolderNew.push(); // Applied with storedMatrixTransformations.transform
        storedMatrixTransformations.transform(graphicsHolder, offset);
        RenderHelper.drawTexture(graphicsHolder, 0, 0, 0, (float)this.w, (float)this.h, 0, 0, 1, 1, facing, ARGB_BLACK + this.color, this.naturalLight ? light : MAX_RENDER_LIGHT);
        graphicsHolder.pop();
    }
}
