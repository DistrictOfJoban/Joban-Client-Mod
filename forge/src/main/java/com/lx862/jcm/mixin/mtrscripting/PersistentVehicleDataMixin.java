package com.lx862.jcm.mixin.mtrscripting;

import com.lx862.jcm.mod.data.DoorAnimationTiming;
import org.mtr.core.data.VehicleExtraData;
import org.mtr.mod.data.PersistentVehicleData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Yanyang: client-side door value ramp at the vehicle's own pace.
 *
 * <p>MTR ramps the door value 0 → 1 in a fixed 3200 ms
 * ({@code doorValue = clamp(doorValue + millis * multiplier / 3200, 0, 1)}).
 * For a vehicle with a declared {@code door_animation_time} the ramp takes the
 * declared open / close duration instead, so everything keyed on the door value
 * — MTR's "which doorways are open" set, the door sounds, PSD / APG doors at
 * the platform, the per-part render windows and the {@code door.value} a door
 * script reads — agrees with the script-driven animation and with the server's
 * departure hold. Vehicles without a declaration keep the 3200 ms ramp.
 */
@Mixin(value = PersistentVehicleData.class, remap = false)
public abstract class PersistentVehicleDataMixin {
    @Shadow
    public abstract int getAdjustedDoorMultiplier(VehicleExtraData vehicleExtraData);

    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = 3200.0), require = 0, expect = 0)
    private double jsblock$doorMoveTime(double original, double railProgress, long millisElapsed, VehicleExtraData vehicleExtraData) {
        final int multiplier = getAdjustedDoorMultiplier(vehicleExtraData);
        if (multiplier == 0) return original;
        return multiplier > 0
                ? DoorAnimationTiming.openTimeOf(vehicleExtraData)
                : DoorAnimationTiming.closeTimeOf(vehicleExtraData);
    }
}
