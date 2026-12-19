package com.lx862.mtrscripting.core.integration;

import com.lx862.jcm.mapping.LoaderImplClient;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.annotation.ValueNullable;
import com.lx862.mtrscripting.core.util.ScriptVector3f;
import org.mtr.mapping.holder.Entity;
import org.mtr.mapping.holder.LivingEntity;
import org.mtr.mapping.holder.MinecraftClient;

public class EntityWrapper {
    private final Entity entity;

    @ApiInternal
    public EntityWrapper(Entity entity) {
        this.entity = entity;
    }

    public String name() {
        return this.entity.getName().getString();
    }

    public String displayName() {
        return this.entity.getDisplayName().getString();
    }

    public String uuid() {
        return this.entity.getUuidAsString();
    }

    public boolean hasPermissionLevel(int permLevel) {
        return this.entity.hasPermissionLevel(permLevel);
    }

    public ScriptVector3f pos() {
        return new ScriptVector3f(this.entity.getPos());
    }

    public ScriptVector3f smoothPos() {
        ScriptVector3f vec = new ScriptVector3f(this.entity.getCameraPosVec(MinecraftClient.getInstance().isPaused() ? 0 : MinecraftClient.getInstance().getTickDelta()));
        vec.sub(new ScriptVector3f(0, entity.getStandingEyeHeight(), 0));
        return vec;
    }

    public ScriptVector3f blockPos() {
        return new ScriptVector3f(this.entity.getBlockPos());
    }

    public float yaw() {
        return entity.getYaw(MinecraftClient.getInstance().isPaused() ? 0 : MinecraftClient.getInstance().getTickDelta());
    }

    public float pitch() {
        return entity.getPitch(MinecraftClient.getInstance().isPaused() ? 0 : MinecraftClient.getInstance().getTickDelta());
    }

    public float bodyYaw() {
        LivingEntity livingEntity = LivingEntity.cast(entity);
        return livingEntity.getBodyYawMapped();
    }

    public ScriptVector3f velocity() {
        return new ScriptVector3f(LoaderImplClient.getEntityVelocity(entity));
    }

    public @ValueNullable EntityWrapper ridingEntity() {
        Entity et = entity.getVehicle();
        if(et == null) return null;
        return new EntityWrapper(et);
    }

    public boolean isNoClip() {
        return entity.getNoClipMapped();
    }

    public boolean isDead() {
        return !entity.isAlive();
    }

    @Override
    public String toString() {
        return "EntityWrapper[uuid=" + this.uuid() + ", name=" + name() + "]";
    }
}
