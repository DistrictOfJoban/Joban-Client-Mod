package com.lx862.jcm.mod.data.pids.preset;

import com.lx862.jcm.mod.block.entity.PIDSBlockEntity;
import com.lx862.jcm.mod.render.RenderHelper;
import org.mtr.core.operation.ArrivalResponse;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongImmutableList;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.holder.World;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.render.StoredMatrixTransformations;

import javax.annotation.Nullable;
import java.util.List;

public abstract class PIDSPresetBase implements RenderHelper {
    public static final float BASE_SCALE = 1/96F;
    private final String id;
    private final String name;
    private final List<String> blacklist;
    protected final Identifier thumbnail;
    public final boolean builtin;
    private final boolean outOfBound;

    public PIDSPresetBase(String id, @Nullable String name, Identifier thumbnail, List<String> blacklistedPIDS, boolean outOfBound, boolean builtin) {
        this.id = id;
        if(name == null) {
            this.name = id;
        } else {
            this.name = name;
        }
        this.outOfBound = outOfBound;
        this.blacklist = blacklistedPIDS;
        this.builtin = builtin;
        this.thumbnail = thumbnail;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Identifier getThumbnail() {
        return thumbnail;
    }

    public boolean outOfBoundAllowed() {
        return this.outOfBound;
    }

    public boolean typeAllowed(String pidsType) {
        return !blacklist.contains(pidsType);
    }

    public abstract int getTextColor();
    public abstract boolean isRowHidden(int row);

    /**
     * Use {@link #update(PIDSDrawContext)} and {@link #draw(PIDSDrawContext)} instead.
     */
    @Deprecated
    public void render(PIDSBlockEntity be, GraphicsHolder graphicsHolder, StoredMatrixTransformations storedMatrixTransformations, World world, BlockPos pos, Direction facing, LongImmutableList targetPlatformIds, ObjectArrayList<ArrivalResponse> arrivals, boolean[] rowHidden, float tickDelta, int x, int y, int width, int height, int light) {
        PIDSDrawContext pidsDrawContext = new PIDSDrawContext(be, graphicsHolder, storedMatrixTransformations, world, pos, facing, targetPlatformIds, arrivals, rowHidden, tickDelta, x, y, width, height, light);
        update(pidsDrawContext);
        draw(pidsDrawContext);
    }

    /**
     * Update the PIDS state (e.g. Invoking scripts). This should only be called once per frame.
     */
    public void update(PIDSDrawContext context) {}

    /**
     * Draw the PIDS out.
     */
    public void draw(PIDSDrawContext context) {}

    public record PIDSDrawContext(
          PIDSBlockEntity blockEntity, GraphicsHolder graphicsHolder, StoredMatrixTransformations transformation,
          World world, BlockPos pos, Direction facing,
          LongImmutableList targetPlatformIds, ObjectArrayList<ArrivalResponse> arrivals, boolean[] rowHidden,
          float tickDelta,
          int x, int y, int width, int height, int light
    ) {}
}