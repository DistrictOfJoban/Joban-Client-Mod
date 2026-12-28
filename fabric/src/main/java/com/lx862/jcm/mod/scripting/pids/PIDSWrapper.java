package com.lx862.jcm.mod.scripting.pids;

import com.lx862.jcm.mod.block.entity.PIDSBlockEntity;
import com.lx862.jcm.mod.data.pids.preset.PIDSPresetBase;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.annotation.ValueNullable;
import com.lx862.mtrscripting.core.util.ScriptVector3f;
import com.lx862.mtrscripting.mod.impl.mtr.pids.ArrivalsWrapper;
import org.mtr.core.data.Station;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongImmutableList;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mod.InitClient;

public class PIDSWrapper {
    private final PIDSBlockEntity be;
    private final ArrivalsWrapper arrivalsWrapper;
    private final LongImmutableList targetPlatformIds;

    private final BlockPos blockPos;
    private final boolean isPlatformNumberHidden;
    private final boolean isAutoDetectPlatform;

    public final String type;
    public final int rows;
    public final int width;
    public final int height;

    @ApiInternal
    public PIDSWrapper(PIDSPresetBase.PIDSDrawContext context) {
        this.be = context.blockEntity();
        this.type = be.getPIDSType();
        this.width = context.width();
        this.height = context.height();
        this.rows = be.getRowAmount();
        this.targetPlatformIds = context.targetPlatformIds();

        this.blockPos = be.getPos2();
        this.isPlatformNumberHidden = be.platformNumberHidden();
        this.isAutoDetectPlatform = be.getPlatformIds().isEmpty();

        this.arrivalsWrapper = new ArrivalsWrapper(context.arrivals());
    }

    public LongImmutableList getTargetPlatformIds() {
        return this.targetPlatformIds;
    }

    public ScriptVector3f blockPos() {
        return new ScriptVector3f(this.blockPos);
    }

    public boolean isKeyBlock() {
        return be.isKeyBlock();
    }

    public boolean isRowHidden(int i) {
        boolean[] rowHidden = be.getRowHidden();
        if(i >= rowHidden.length) {
            return false;
        } else {
            return rowHidden[i];
        }
    }

    public @ValueNullable String getCustomMessage(int i) {
        String[] customMessages = be.getCustomMessages();
        return i >= customMessages.length ? null : customMessages[i];
    }

    public boolean isPlatformNumberHidden() {
        return this.isPlatformNumberHidden;
    }

    public boolean isPlatformAutoDetected() {
        return this.isAutoDetectPlatform;
    }

    public @ValueNullable Station station() {
        return InitClient.findStation(this.blockPos);
    }

    public ArrivalsWrapper arrivals() {
        return this.arrivalsWrapper;
    }
}
