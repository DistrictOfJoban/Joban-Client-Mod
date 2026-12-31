package com.lx862.jcm.mod.extra;

import com.lx862.jcm.mixin.mtrpatch.OptimizedRendererAccessorMixin;
import com.lx862.jcm.mixin.mtrpatch.OptimizedRendererWrapperAccessorMixin;
import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.mtrscripting.mod.impl.mtr.util.MTRWrapperJS;
import it.unimi.dsi.fastutil.longs.Long2IntArrayMap;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.OptimizedRenderer;
import org.mtr.mapping.render.shader.ModShaderHandler;
import org.mtr.mapping.render.shader.ShaderManager;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.CustomResourceTools;

import java.nio.file.FileSystems;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class JCMPatchForMTR {
    private final static int RAIL_CULLING_AREA_LIMIT = Integer.MAX_VALUE / 2;
    private static boolean cachedRenderingShadow = false;
    private static final Long2IntArrayMap liftInstructions = new Long2IntArrayMap();
    public static Identifier LIFT_DING_SOUND = new Identifier("minecraft:block.note_block.pling");
    public static Map<BlockPos, BlockState> cachedRailNodeState = new HashMap<>();
    public static boolean isSitting = false;
    public static boolean wasSneaking = false;

    /**
     * Reload optimized rendering shaders.<br>
     * This was originally a part of {@link OptimizedRenderer#beginReload()}, however reloading shaders is quite heavy and memory intensive.<br>
     * It should only be done once during resource reload, hence it has been moved here to increase model loading speed.
     */
    public static void reloadOptimizedRenderingShader() {
        OptimizedRenderer optimizedRenderer = ((OptimizedRendererWrapperAccessorMixin)(Object) CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER).getOptimizedRenderer();
        ShaderManager shaderManager = ((OptimizedRendererAccessorMixin)(Object) optimizedRenderer).getShaderManager();
        shaderManager.reloadShaders();
    }

    public static void tick() {
        if(MinecraftClient.getInstance().getPlayerMapped() != null) {
            if(JCMClientConfig.INSTANCE.mtrPatch.allowCameraLowering.value()) {
                boolean isPlayerSneaking = MinecraftClient.getInstance().getPlayerMapped().isSneaking();
                if(MTRWrapperJS.Data.getPlayerMountedVehicle() == null) {
                    JCMPatchForMTR.isSitting = false;
                } else {
                    if(isPlayerSneaking && !JCMPatchForMTR.wasSneaking) {
                        JCMPatchForMTR.isSitting = !JCMPatchForMTR.isSitting;
                    }
                }
                JCMPatchForMTR.wasSneaking = isPlayerSneaking;
            } else {
                JCMPatchForMTR.isSitting = false;
            }
        }
    }

    /**
     * Resolve from a relative path to an absolute path.<br>
     * Unlike MTR's method, this can resolve path traversals like ../, which is used in NTE resource packs
     * @param basePath The base identifier path
     * @param resource The relative path
     * @param extension The file extension
     * @return An identifier with the absolute path.
     */
    public static Identifier resolveRelativePath(String basePath, String resource, String extension) {
        if (resource.contains(":")) { // Assume it is already an identifier
            return CustomResourceTools.formatIdentifierWithDefault(resource, extension);
        } else {
            Identifier basePathId = new Identifier(basePath);
            String relative = resource.toLowerCase(Locale.ROOT).replace('\\', '/');

            // getParent() is null for a single-segment path (e.g.
            // "mtr:script.js"), which would NPE; resolve the bare relative
            // path itself in that case instead.
            final java.nio.file.Path basePathFile = FileSystems.getDefault().getPath(basePathId.getPath());
            final java.nio.file.Path parentPath = basePathFile.getParent();
            final String resolvedPath = (parentPath == null ? java.nio.file.Path.of(relative) : parentPath.resolve(relative))
                    .normalize().toString().replace('\\', '/');
            return CustomResourceTools.formatIdentifier(basePathId.getNamespace() + ":" + resolvedPath, extension);
        }
    }

    /** Clear every per-world cache (client join): liftInstructions keyed by
     *  lift id survived server switches and produced stale arrival detection. */
    public static void clearClientCaches() {
        cachedRailNodeState.clear();
        liftInstructions.clear();
    }

    public static void updateRenderingShadow() {
        cachedRenderingShadow = ModShaderHandler.renderingShadows();
    }

    public static boolean isRenderingShadow() {
        return cachedRenderingShadow;
    }

    public static boolean liftJustArrived(long liftId, int currentInstructionSize) {
        long lastValue = liftInstructions.getOrDefault(liftId, currentInstructionSize);
        boolean liftJustArrived = currentInstructionSize == 0 && lastValue == 1;
        liftInstructions.put(liftId, currentInstructionSize);
        return liftJustArrived;
    }

    public static boolean shouldSkipCullingTask(double lowX, double lowY, double lowZ, double highX, double highY, double highZ) {
        // Exceeds max limit, not gonna bother checking
        if(Math.max(0, highX - lowX) * Math.max(0, highY - lowY) * Math.max(0, highZ - lowZ) > RAIL_CULLING_AREA_LIMIT) {
            return true;
        }
        return false;
    }

    public static Box clampBoundingBoxToRenderDistance(Vector3d pos, int renderDistance, double lowX, double lowY, double lowZ, double highX, double highY, double highZ) {
        int blocksPerSide = ((renderDistance * 16) + 1)/2;
        double clampLowX = pos.getXMapped() - blocksPerSide;
        double clampLowZ = pos.getZMapped() - blocksPerSide;
        double clampHighX = pos.getXMapped() + blocksPerSide;
        double clampHighZ = pos.getZMapped() + blocksPerSide;

        double minX = Math.max(lowX, clampLowX);
        double maxX = Math.min(highX, clampHighX);
        double minZ = Math.max(lowZ, clampLowZ);
        double maxZ = Math.min(highZ, clampHighZ);

        if (minX > maxX || minZ > maxZ) {
            return Box.from(pos);
        }

        return new Box(minX, lowY, minZ, maxX, highY, maxZ);
    }
}
