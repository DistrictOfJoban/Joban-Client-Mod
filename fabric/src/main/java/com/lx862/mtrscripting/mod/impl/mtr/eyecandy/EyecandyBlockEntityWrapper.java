package com.lx862.mtrscripting.mod.impl.mtr.eyecandy;

import com.lx862.jcm.mapping.LoaderImpl;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.config.EyecandyCustomConfig;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.config.ante.ConfigResponder;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.config.ante.ConfigResponderStorage;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.config.JCMBlockEyecandyExtra;
import com.lx862.jcm.mod.data.BlockProperties;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.util.ScriptVector3f;
import com.lx862.mtrscripting.mod.resource.MtrScriptingResourceManager;
import org.mtr.mapping.holder.*;
import org.mtr.mod.block.BlockEyeCandy;
import org.mtr.mod.block.IBlock;

import java.util.HashMap;
import java.util.Map;

public class EyecandyBlockEntityWrapper {
    private final BlockEyeCandy.BlockEntity be;

    private final Map<String, String> customConfigs;

    private final Map<String, String> legacyDefaultConfig;

    /* Note: Field access for backward compatibility only, you should use the getter functions. */
    @Deprecated
    public final String prefabId;
    @Deprecated
    public final float translateX;
    @Deprecated
    public final float translateY;
    @Deprecated
    public final float translateZ;
    @Deprecated
    public final float rotateX;
    @Deprecated
    public final float rotateY;
    @Deprecated
    public final float rotateZ;
    @Deprecated
    public final boolean fullLight;

    public EyecandyBlockEntityWrapper(BlockEyeCandy.BlockEntity be) {
        this.be = be;
        this.prefabId = be.getModelId();
        this.translateX = be.getTranslateX();
        this.translateY = be.getTranslateY();
        this.translateZ = be.getTranslateZ();
        this.rotateX = be.getRotateX();
        this.rotateY = be.getRotateY();
        this.rotateZ = be.getRotateZ();
        this.fullLight = be.getFullBrightness();
        this.customConfigs = new HashMap<>(((JCMBlockEyecandyExtra)be).jsblock$getCustomConfig());
        this.legacyDefaultConfig = new HashMap<>();

        EyecandyCustomConfig legacyDefaultConfigValue = MtrScriptingResourceManager.eyecandy.getScriptConfig(this.prefabId, true);
        if(legacyDefaultConfigValue != null) {
            legacyDefaultConfigValue.entries().forEach(e -> {
                this.legacyDefaultConfig.put(e.id(), e.defaultValue());
            });
        }
    }

    public String getModelId() {
        return this.prefabId;
    }

    /**
     * The client world's weather: {@code "clear"}, {@code "rain"} or
     * {@code "thunder"} — the same value the native eyecandy snapshot's
     * weather byte (ABI 15, offset 67) carries for C++ scripts, so JS
     * and C++ eyecandy logic can share display decisions (e.g. rain-only
     * awning variants). Always {@code "clear"} without a loaded world.
     */
    public String getWeather() {
        return com.lx862.mtrscripting.core.integration.MinecraftClientWrapper.worldWeather();
    }

    public float getTranslateX() {
        return this.translateX;
    }

    public float getTranslateY() {
        return this.translateY;
    }

    public float getTranslateZ() {
        return this.translateZ;
    }

    public float getRotateX() {
        return this.rotateX;
    }

    public float getRotateY() {
        return this.rotateY;
    }

    public float getRotateZ() {
        return this.rotateZ;
    }

    public boolean getFullBrightness() {
        return this.fullLight;
    }

    public ScriptVector3f pos() {
        ScriptVector3f realPos = new ScriptVector3f(be.getPos2());
        realPos.add(getTranslateX(), getTranslateY(), getTranslateZ());
        return realPos;
    }

    public ScriptVector3f blockPos() {
        return new ScriptVector3f(be.getPos2());
    }

    public Direction facing() {
        return IBlock.getStatePropertySafe(be.getCachedState2(), BlockProperties.FACING);
    }

    public float facingAngle() {
        return facing().asRotation();
    }

    public boolean isCrosshairTarget() {
        if(MinecraftClient.getInstance().getCameraEntityMapped() == null) return false;

        HitResult hitResult = MinecraftClient.getInstance().getCameraEntityMapped().raycast(20.0, 0, false);
        if(BlockHitResult.isInstance(hitResult)) {
            return BlockHitResult.cast(hitResult).getBlockPos().equals(be.getPos2());
        }
        return false;
    }

    public int redstoneLevel() {
        World world = be.getWorld2();
        if(world == null) return 0;

        return LoaderImpl.getRedstoneLevel(World.cast(MinecraftClient.getInstance().getWorldMapped()), blockPos().rawBlockPos());
    }

    public String getCustomConfig(String key) {
        String config = getCustomConfig(key, null);
        if(config != null) return config;
        return legacyDefaultConfig.get(key);
    }

    public String getCustomConfig(String key, String fallback) {
        return customConfigs.getOrDefault(key, fallback);
    }

    @Deprecated
    public void registerCustomConfig(ConfigResponder configResponder) {
        ConfigResponderStorage.registerEyecandy(getModelId(), configResponder);
    }

    @Deprecated
    public void sendUpdateC2S() {
    }

    /**
     * Equivalent to {@link EyecandyBlockEntityWrapper#blockPos()} and {@link ScriptVector3f#rawBlockPos()}
     * For backward compatibility of scripts designed for Nemo's Transit Expansion (NTE)
     */
    @Deprecated
    public BlockPos getWorldPos() {
        return blockPos().rawBlockPos();
    }

    /**
     * Equivalent to {@link EyecandyBlockEntityWrapper#blockPos()}
     * For backward compatibility of scripts designed for Nemo's Transit Expansion (NTE)
     */
    @Deprecated
    public ScriptVector3f getWorldPosVector3f() {
        return blockPos();
    }

    /**
     * Equivalent to {@link EyecandyBlockEntityWrapper#pos()}
     * For backward compatibility of scripts designed for Aphrodite's Nemo's Transit Expansion (ANTE)
     */
    @Deprecated
    public ScriptVector3f getTransformPosVector3f() {
        return pos();
    }

    /**
     * be.getModelId() returns the up-to-date model id, prefabId is cached.
     */
    @ApiInternal
    public boolean modelChanged(String modelId) {
        return !modelId.equals(be.getModelId());
    }

    /* Yanyang: upstream removed this helper in v2.3.0-prerelease.2 (their own
       code no longer calls it), but the native instance sweeper in
       NativeContentDriver still invalidates eyecandy instances through it. */
    @ApiInternal
    public boolean removed() {
        return be.isRemoved2() || be.getWorld2().getBlockEntity(blockPos().rawBlockPos()) == null;
    }
}
