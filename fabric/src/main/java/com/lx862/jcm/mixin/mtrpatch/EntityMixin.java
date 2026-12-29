package com.lx862.jcm.mixin.mtrpatch;

import com.lx862.jcm.mod.extra.JCMPatchForMTR;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.mtr.mapping.holder.ClientPlayerEntity;
import org.mtr.mapping.holder.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** For re-implementing shift-to-sit feature in MTR 3 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Shadow
    public abstract World getWorld();

    @Inject(method = "getStandingEyeHeight", at = @At("HEAD"), cancellable = true)
    private void jsblock$sitPlayerOnVehicle(CallbackInfoReturnable<Float> cir) {
        if (getWorld() != null && getWorld().isClient()) {
            ClientPlayerEntity playerEntity = MinecraftClient.getInstance().getPlayerMapped();
            if(playerEntity != null) {
                if(((Entity)(Object)this) == playerEntity.data && JCMPatchForMTR.isSitting) {
                    cir.setReturnValue(1.27F);
                }
            }
        }
    }
}
