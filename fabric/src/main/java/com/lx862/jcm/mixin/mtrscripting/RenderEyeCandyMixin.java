package com.lx862.jcm.mixin.mtrscripting;

import com.lx862.mtrscripting.core.util.ScriptVector3f;
import com.lx862.mtrscripting.mod.resource.EyecandyResourceProvider;
import com.lx862.mtrscripting.mod.resource.MtrScriptingResourceManager;
import com.lx862.mtrscripting.mod.impl.mtr.MTRContentScripting;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.EyeCandyScriptContext;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.EyeCandyScriptInstance;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.EyecandyBlockEntityWrapper;
import com.lx862.mtrscripting.core.primitive.ParsedScript;
import com.lx862.mtrscripting.core.primitive.UniqueKey;
import com.lx862.mtrscripting.core.primitive.ScriptInstance;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.holder.World;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mapping.mapper.OptimizedRenderer;
import org.mtr.mod.block.BlockEyeCandy;
import org.mtr.mod.block.IBlock;
import org.mtr.mod.render.RenderEyeCandy;
import org.mtr.mod.render.StoredMatrixTransformations;
import com.lx862.jcm.mod.render.EyeCandyTransformCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.WeakHashMap;

@Mixin(value = RenderEyeCandy.class, remap = false)
public class RenderEyeCandyMixin {
    private static final Map<BlockEyeCandy.BlockEntity, EyeCandyTransformCache> TRANSFORMS = new WeakHashMap<>();

    private static StoredMatrixTransformations transformOf(BlockEyeCandy.BlockEntity blockEntity, Direction facing) {
        EyeCandyTransformCache cache = TRANSFORMS.get(blockEntity);
        if (cache == null) {
            cache = new EyeCandyTransformCache();
            TRANSFORMS.put(blockEntity, cache);
        }
        if (!cache.matches(blockEntity, facing)) {
            /* Rebuild swaps in a fresh anchored holder — safe even mid-frame:
               in-flight pooled snapshots copied the old consumers at acquire
               time and never alias this list. */
            cache.rebuild(blockEntity, facing);
        }
        return cache.transform;
    }

    @Inject(method = "render(Lorg/mtr/mod/block/BlockEyeCandy$BlockEntity;FLorg/mtr/mapping/mapper/GraphicsHolder;II)V", at = @At(value = "INVOKE", target = "Lorg/mtr/mod/block/BlockEyeCandy$BlockEntity;getModelId()Ljava/lang/String;"), cancellable = true)
    public void jsblock$executeAndRenderScript(BlockEyeCandy.BlockEntity blockEntity, float tickDelta, GraphicsHolder graphicsHolder, int light, int overlay, CallbackInfo ci) {
        World world = blockEntity.getWorld2();
        if(world == null) return;
        if(world.getBlockEntity(blockEntity.getPos2()) == null) return; // Cached BE can continue to render outside the render distance

        String eyecandyId = blockEntity.getModelId();
        EyecandyResourceProvider.EyecandyScriptConfiguration eyecandyScriptEntry = MtrScriptingResourceManager.eyecandy.getScriptEntry(eyecandyId);
        if(eyecandyScriptEntry == null) return;
        String nativeId=MtrScriptingResourceManager.eyecandy.getScriptEntryId(eyecandyId);
        if(com.lx862.jcm.nativeapi.NativeScriptManager.isLoaded(nativeId)) {
            Direction facing=IBlock.getStatePropertySafe(world,blockEntity.getPos2(),BlockEyeCandy.FACING);
            /* Cached base (rebuilt only on NBT change): invoke replays every
               draw call against pooled snapshots seeded from this base, so
               the cached instance serves directly as the replay root. */
            StoredMatrixTransformations transforms=transformOf(blockEntity, facing);
            /* Shadow-pass guard, the same discipline the JS branch below has:
               during the shader shadow phase the native script must NOT run
               again (no re-render, no context reset, no event consumption, no
               sounds, no texture uploads) — only the draw calls captured by
               the last main pass replay, so shadow-casting models keep their
               silhouette. */
            com.lx862.jcm.nativeapi.NativeContentDriver.eyecandy(nativeId,blockEntity,world,transforms,facing,light,OptimizedRenderer.renderingShadows());
            if(MtrScriptingResourceManager.eyecandy.isScriptControlledRendering(eyecandyId)) ci.cancel();
            /* Yanyang: mixed entries (JS + C++ modules under one script id)
               keep running — the JS part below executes in addition to the
               native modules above; ci.cancel() only suppresses MTR's
               built-in model, not the rest of this injector. */
        }
        ParsedScript parsedScript = eyecandyScriptEntry.parsedScript();
        if(parsedScript == null) return; /* native-only entry: nothing left to drive */

        ScriptInstance<EyecandyBlockEntityWrapper> scriptInstance = MTRContentScripting.getScriptManager().getInstanceManager().getInstance(new UniqueKey("eyecandy", eyecandyId, blockEntity.getPos2().getX(), blockEntity.getPos2().getY(), blockEntity.getPos2().getZ()), () -> new EyeCandyScriptInstance(blockEntity, new EyeCandyScriptContext(blockEntity), parsedScript));
        if(!(scriptInstance instanceof EyeCandyScriptInstance)) return;

        if(MtrScriptingResourceManager.eyecandy.isScriptControlledRendering(eyecandyId)) {
            ci.cancel();
        }

        EyeCandyScriptInstance eyeCandyScriptInstance = (EyeCandyScriptInstance) scriptInstance;
        EyeCandyScriptContext eyeCandyScriptContext = (EyeCandyScriptContext)scriptInstance.getContextObject();

        if(!OptimizedRenderer.renderingShadows()) {
            EyecandyBlockEntityWrapper eyecandyWrapper = new EyecandyBlockEntityWrapper(blockEntity);
            scriptInstance.setWrapperObject(eyecandyWrapper);
            scriptInstance.getScript().invokeRenderFunctions(scriptInstance, () -> {
                eyeCandyScriptInstance.updateRenderer(eyeCandyScriptContext.getRenderManager());
                eyeCandyScriptInstance.updateSound(eyeCandyScriptContext.getSoundManager());
                eyeCandyScriptContext.resetForNextRun();
            });
        }

        Direction facing = IBlock.getStatePropertySafe(blockEntity.getWorld2(), blockEntity.getPos2(), BlockEyeCandy.FACING);

        /* Same cached base as the native path (see above). */
        StoredMatrixTransformations storedMatrixTransformations = transformOf(blockEntity, facing);

        eyeCandyScriptInstance.getRenderManager().invoke(world, storedMatrixTransformations, facing, light);
        eyeCandyScriptInstance.getSoundManager().invoke(world, new ScriptVector3f(blockEntity.getPos2()));
    }
}
