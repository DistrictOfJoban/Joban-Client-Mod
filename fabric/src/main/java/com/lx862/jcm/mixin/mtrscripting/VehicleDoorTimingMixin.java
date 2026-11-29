package com.lx862.jcm.mixin.mtrscripting;

import com.lx862.jcm.mod.data.DoorAnimationTiming;
import org.mtr.core.data.Vehicle;
import org.mtr.core.data.VehicleExtraData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Yanyang: custom door timings on the SERVER (common code — MTR's
 * {@code Vehicle} runs on the dedicated server and in singleplayer).
 *
 * <p>MTR's departure logic is two constants in {@code Vehicle}:
 * <ul>
 *   <li>{@code simulateStopped}: {@code doorCloseTime = max(dwell / 2, dwell - 3200 - 1000)}
 *       — the doors are commanded closed 3.2 s (door move) + 1 s (safety) before
 *       the scheduled departure;</li>
 *   <li>{@code simulate}: {@code doorCooldown = doorTarget ? 4200 : countdown} — after the
 *       close command the train is held for exactly 3.2 s + 1 s before it may
 *       start moving ({@code startUp} only proceeds once the cooldown is 0).</li>
 * </ul>
 * Both are replaced by the vehicle's declared close duration
 * ({@code door_animation_time} → {@link DoorAnimationTiming}), so a train with a
 * 6 s closing animation is commanded to close 6 s + 1 s before departure and
 * holds until its doors are <em>fully closed</em> plus the 1 s delay — instead
 * of leaving 3.2 s after the close command with doors still moving. Vehicles
 * without a declaration keep MTR's 3200 / 4200 ms unchanged.
 *
 * <p>{@code require = 0}: an MTR update that restructures these methods only
 * reverts to vanilla timing; it never crashes the server.
 */
@Mixin(value = Vehicle.class, remap = false)
public abstract class VehicleDoorTimingMixin {
    @Shadow
    @Final
    public VehicleExtraData vehicleExtraData;

    /** The hold after the doors are commanded closed (and after a door override). */
    @ModifyConstant(method = "simulate", constant = @Constant(longValue = 4200L), require = 0, expect = 0)
    private long jsblock$departureHold(long original) {
        return DoorAnimationTiming.departureHold(vehicleExtraData);
    }

    /** How long before the scheduled departure the doors are commanded closed. */
    @ModifyConstant(method = "simulateStopped", constant = @Constant(longValue = 3200L), require = 0, expect = 0)
    private long jsblock$doorCloseBudget(long original) {
        return DoorAnimationTiming.closeTimeOf(vehicleExtraData);
    }
}
