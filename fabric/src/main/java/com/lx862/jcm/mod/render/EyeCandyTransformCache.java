package com.lx862.jcm.mod.render;

import org.mtr.mapping.holder.BlockPos;
import org.mtr.mapping.holder.Direction;
import org.mtr.mod.block.BlockEyeCandy;
import org.mtr.mod.render.StoredMatrixTransformations;

/**
 * Per-block-entity transform cache for the eyecandy script renderer.
 *
 * <p>This class deliberately lives in a NORMAL package rather than
 * {@code com.lx862.jcm.mixin}. It used to be a private nested class of
 * {@code RenderEyeCandyMixin}; Sponge Mixin treats every class under the
 * package declared by {@code jsblock.mixins.json} / {@code mtrscripting.mixins.json}
 * ({@code com.lx862.jcm.mixin}) as mixin-owned, so when a block-entity
 * renderer registry resolved the nested class it threw
 * {@code IllegalClassLoadError} and aborted the resource reload (the client
 * stayed on the loading overlay and vanilla dropped every selected pack).
 * Keeping the cache in a regular package means the Mixin transformer never
 * claims it.
 *
 * <p><b>Capture discipline:</b> the cached consumer must capture PRIMITIVES
 * only. The caller's map is a {@link java.util.WeakHashMap} keyed by the block
 * entity — a lambda capturing {@code be} would be stored in the value and
 * strongly reference the key, making the entry permanently reachable (the
 * classic WeakHashMap self-reference leak).
 *
 * <p><b>World anchor:</b> the cached holder is built with MTR's own
 * {@code RenderEyeCandy} base pattern — the 4-arg constructor carrying the
 * block's world position, with ONLY local transforms (NBT translate +
 * rotations) as consumers.
 */
public final class EyeCandyTransformCache {
    public StoredMatrixTransformations transform;
    public int px, py, pz;
    public float tx, ty, tz, rx, ry, rz;
    public Direction facing;
    public boolean initialized;

    public boolean matches(BlockEyeCandy.BlockEntity be, Direction facing) {
        BlockPos pos = be.getPos2();
        return this.initialized
                && this.px == pos.getX() && this.py == pos.getY() && this.pz == pos.getZ()
                && this.tx == be.getTranslateX() && this.ty == be.getTranslateY() && this.tz == be.getTranslateZ()
                && this.rx == be.getRotateX() && this.ry == be.getRotateY() && this.rz == be.getRotateZ()
                && this.facing == facing;
    }

    public void rebuild(BlockEyeCandy.BlockEntity be, Direction facing) {
        final BlockPos pos = be.getPos2();
        /* Primitives only — see the capture discipline note above. */
        final double bx = 0.5 + pos.getX(), by = pos.getY(), bz = 0.5 + pos.getZ();
        final float ltx = be.getTranslateX(), lty = be.getTranslateY(), ltz = be.getTranslateZ();
        final float lrx = be.getRotateX(), lry = be.getRotateY(), lrz = be.getRotateZ();
        final float facingRot = -(float) Math.toRadians(facing.asRotation()) + (float) Math.PI;
        /* 4-arg world anchor (MTR's RenderEyeCandy pattern): consumers carry
           ONLY the local NBT translate + rotations. */
        final StoredMatrixTransformations transform = new StoredMatrixTransformations(bx, by, bz);
        transform.add(gh -> {
            gh.translate(ltx, lty, ltz);
            gh.rotateYRadians(facingRot);
            gh.rotateXRadians(lrx + (float) Math.PI);
            gh.rotateYRadians(lry);
            gh.rotateZRadians(lrz);
        });
        this.transform = transform;
        this.px = pos.getX();
        this.py = pos.getY();
        this.pz = pos.getZ();
        this.tx = ltx;
        this.ty = lty;
        this.tz = ltz;
        this.rx = lrx;
        this.ry = lry;
        this.rz = lrz;
        this.facing = facing;
        this.initialized = true;
    }
}
