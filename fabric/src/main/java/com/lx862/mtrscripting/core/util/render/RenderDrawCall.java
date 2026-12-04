package com.lx862.mtrscripting.core.util.render;

import com.lx862.mtrscripting.core.annotation.ValueNullable;
import com.lx862.mtrscripting.core.api.ScriptResultCall;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.util.Matrices;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.Vector3d;
import org.mtr.mapping.holder.World;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.render.StoredMatrixTransformations;

public abstract class RenderDrawCall<T extends RenderDrawCall<?>> implements ScriptResultCall {
    protected StoredMatrixTransformations storedMatrixTransformations;

    public T matrices(@ValueNullable Matrices matrices) {
        if(matrices != null) {
            this.storedMatrixTransformations = matrices.compileStoredMatrixTransformations();
        } else {
            this.storedMatrixTransformations = null;
        }
        return (T)this;
    }

    @ApiInternal
    protected T setMatrices(StoredMatrixTransformations m) {
        this.storedMatrixTransformations = m;
        return (T)this;
    }

    @ApiInternal
    public void setupTransform(World world, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        if (this.storedMatrixTransformations != null) {
            storedMatrixTransformations.add(graphicsHolder -> graphicsHolder.rotateXDegrees(180));
            storedMatrixTransformations.add(this.storedMatrixTransformations);
            storedMatrixTransformations.add(graphicsHolder -> graphicsHolder.rotateXDegrees(-180));
        }
    }

    @ApiInternal
    public abstract void enqueue(World world, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light);

    @ApiInternal
    public void run(World world, GraphicsHolder graphicsHolder, Vector3d offset, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
    }
}
