package com.lx862.jcm.mixin.mtrpatch;

import org.mtr.core.data.SavedRailBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Used to optimize the platform sorting in Railway Sign
 * Double.parseDouble throws a NumberFormatException for invalid number, which is quite expensive everytime it's thrown.
 * So just reject anything that doesn't look like a number, before leaving the complex logic to Double.parseDouble.
 */
@Mixin(value = SavedRailBase.class, remap = false)
public class SavedRailBaseMixin {
    @Inject(method = "isNumber", at = @At("HEAD"), cancellable = true)
    private static void jsblock$fastReject(String text, CallbackInfoReturnable<Boolean> cir) {
        String s = text.trim();
        if(s.isEmpty()) {
            cir.setReturnValue(false);
            return;
        }

        char c = s.charAt(0);
        if(c != '+' && c != '-' && c != '.' && !(c >= '0' && c <= '9') && c != 'N' && c != 'I') {
            cir.setReturnValue(false);
        }
    }
}
