package com.lx862.jcm.mod.scripting.pids;

import com.lx862.jcm.mod.render.RenderHelper;
import com.lx862.mtrscripting.mod.util.JSUtil;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.holder.Vector3d;
import org.mtr.mapping.holder.World;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.render.MainRenderer;
import org.mtr.mod.render.QueuedRenderLayer;
import org.mtr.mod.render.StoredMatrixTransformations;

import static com.lx862.jcm.mod.render.RenderHelper.*;

public class TextureWrapper extends PIDSDrawCall<TextureWrapper> {
    protected Identifier textureId;
    protected int color;
    protected boolean naturalLight = false;
    protected float u1;
    protected float v1;
    protected float u2;
    protected float v2;
    protected QueuedRenderLayer renderType;

    protected TextureWrapper() {
        super(20, 20);
        this.textureId = null;
        this.color = ARGB_WHITE;
        this.u1 = 0;
        this.v1 = 0;
        this.u2 = 1;
        this.v2 = 1;
        this.renderType = QueuedRenderLayer.LIGHT_2;
    }

    public static TextureWrapper create() {
        return new TextureWrapper();
    }

    public static TextureWrapper create(String comment) {
        return create();
    }

    public TextureWrapper texture(String id) {
        return texture(JSUtil.parseId(id));
    }

    public TextureWrapper texture(Identifier id) {
        this.textureId = id;
        return this;
    }

    public TextureWrapper color(int color) {
        this.color = 0xFF000000 | color;
        return this;
    }

    public TextureWrapper alpha(float alpha) {
        if(alpha < 0 || alpha > 1) throw new IllegalArgumentException("Alpha [" + alpha + "] out of range 0.0 - 1.0!");
        int alphaValue = Math.round(alpha*255);
        this.color = (alphaValue << 24) | (color & 0x00FFFFFF);
        return this;
    }

    public TextureWrapper uv(float u1, float v1, float u2, float v2) {
        this.u1 = u1;
        this.v1 = v1;
        this.u2 = u2;
        this.v2 = v2;
        return this;
    }

    public TextureWrapper uv(float u2, float v2) {
        this.u1 = 0;
        this.v1 = 0;
        this.u2 = u2;
        this.v2 = v2;
        return this;
    }

    public TextureWrapper naturalLight() {
        return naturalLight(true);
    }

    public TextureWrapper naturalLight(boolean bl) {
        this.naturalLight = bl;
        return this;
    }

    public TextureWrapper renderType(String renderType) {
        this.renderType = QueuedRenderLayer.valueOf(renderType);
        return this;
    }

    @Override
    public void validate() {
        if(this.textureId == null) throw new IllegalArgumentException("texture must be filled");
    }

    @Override
    public void enqueue(World world, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        MainRenderer.scheduleRender(this.textureId, false, this.renderType, (graphicsHolderNew, offset) -> {
            run(world, graphicsHolderNew, offset, storedMatrixTransformations, facing, light);
        });
    }

    @Override
    public void run(World world, GraphicsHolder graphicsHolder, Vector3d offset, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        //          graphicsHolderNew.push(); // Applied with storedMatrixTransformations.transform
        storedMatrixTransformations.transform(graphicsHolder, offset);
        RenderHelper.drawTexture(graphicsHolder, 0, 0, 0, (float)this.w, (float)this.h, this.u1, this.v1, this.u2, this.v2, facing, this.color, this.naturalLight ? light : MAX_RENDER_LIGHT);
        graphicsHolder.pop();
    }
}
