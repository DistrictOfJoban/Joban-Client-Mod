package com.lx862.jcm.mixin.mtrscripting;

import com.lx862.jcm.mod.data.DoorAnimationTiming;
import com.lx862.mtrscripting.mod.impl.mtr.vehicle.DoorAnimationHost;
import com.lx862.mtrscripting.mod.resource.MtrScriptingResourceManager;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectDoubleImmutablePair;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectIntImmutablePair;
import org.mtr.mapping.holder.Box;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mod.data.PersistentVehicleData;
import org.mtr.mod.data.VehicleExtension;
import org.mtr.mod.generated.resource.ModelPropertiesPartSchema;
import org.mtr.mod.render.QueuedRenderLayer;
import org.mtr.mod.render.StoredMatrixTransformations;
import org.mtr.mod.resource.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ModelPropertiesPart.class, remap = false)
public class ModelPropertiesPartMixin extends ModelPropertiesPartSchema {
    protected ModelPropertiesPartMixin(PartCondition condition, RenderStage renderStage, PartType type, double displayXPadding, double displayYPadding, String displayColorCjk, String displayColor, double displayMaxLineHeight, double displayCjkSizeRatio, double displayPadZeros, DisplayType displayType, String displayDefaultText, double doorXMultiplier, double doorZMultiplier, DoorAnimationType doorAnimationType, long renderFromOpeningDoorTime, long renderUntilOpeningDoorTime, long renderFromClosingDoorTime, long renderUntilClosingDoorTime, long flashOffTime, long flashOnTime) {
        super(condition, renderStage, type, displayXPadding, displayYPadding, displayColorCjk, displayColor, displayMaxLineHeight, displayCjkSizeRatio, displayPadZeros, displayType, displayDefaultText, doorXMultiplier, doorZMultiplier, doorAnimationType, renderFromOpeningDoorTime, renderUntilOpeningDoorTime, renderFromClosingDoorTime, renderUntilClosingDoorTime, flashOffTime, flashOnTime);
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void jsblock$hideDisplayParts(Identifier texture, StoredMatrixTransformations storedMatrixTransformations, VehicleExtension vehicle, int carNumber, int[] scrollingDisplayIndexTracker, int light, ObjectArrayList<ObjectDoubleImmutablePair<Box>> openDoorways, boolean fromResourcePackCreator, CallbackInfo ci) {
        /* Only DISPLAY parts ever consult the script registry, and the car's
           vehicle id is available O(1) from the immutable car list. The old
           body ran vehicle.getVehicleCarsAndPositions() here — a FULL
           position-tree rebuild per model part per car per frame (P x N
           builds where 1 already happens elsewhere each frame) — and NPE'd
           when MTR passes a null vehicle (stored-model render path with
           optimized rendering off). (Upstream prerelease.3 makes the same
           DISPLAY-only + immutableVehicleCars change in a simpler form.) */
        if(type != PartType.DISPLAY || vehicle == null) return;
        final int carCount = vehicle.vehicleExtraData.immutableVehicleCars.size();
        if(carNumber < 0 || carNumber >= carCount) return;
        final String vehicleId = vehicle.vehicleExtraData.immutableVehicleCars.get(carNumber).getVehicleId();
        if(MtrScriptingResourceManager.vehicle.shouldHideDisplayParts(vehicleId)) {
            ci.cancel();
        }
    }

    /* ------------------------------------------------------------------ */
    /* Yanyang: script-driven door animation (door_animation_type)         */
    /*                                                                     */
    /* MTR's renderNormal lambda positions a door part with two calls:     */
    /*   x = partDetails.x + doorAnimationType.getDoorAnimationX(doorXMultiplier, flipped, max(doorValue, doorWidth)) */
    /*   z = partDetails.z + (door ? persistentVehicleData.getInterpolatedDoorValue(type, doorZMultiplier, flipped, doorWidth, opening) : 0) */
    /* For a vehicle whose mtr_custom_resources.json entry names a script,  */
    /* both answers come from that script instead (JS getDoorAnimation /   */
    /* C++ door_animation, native ABI 17). Every other vehicle keeps the   */
    /* built-in curve: the redirects fall through to the original call.    */
    /* The lambda's PartDetails parameter is package-private in MTR, so it  */
    /* is captured with @Coerce and its doorway box is read reflectively   */
    /* (cached Fields — no duck mixin, so an MTR update can never fail the  */
    /* mixin apply). require = 0 keeps a future MTR rename of the lambda   */
    /* from crashing the game: the feature then simply reports "hook not   */
    /* applied" (DoorAnimationHost warns once) instead of taking the       */
    /* client down.                                                         */
    /* ------------------------------------------------------------------ */

    @Redirect(method = "lambda$renderNormal$25", at = @At(value = "INVOKE", target = "Lorg/mtr/mod/resource/DoorAnimationType;getDoorAnimationX(DZD)D"), require = 0, expect = 0)
    private double jsblock$doorAnimationX(DoorAnimationType type, double door, boolean negate, double x, boolean flashing, VehicleExtension vehicle, ObjectArrayList<ObjectDoubleImmutablePair<Box>> openDoorways, GraphicsHolder graphicsHolder, int light, ObjectIntImmutablePair<QueuedRenderLayer> renderProperties, @Coerce Object partDetails) {
        if(vehicle == null || doorXMultiplier == 0 && doorZMultiplier == 0 || !DoorAnimationHost.isDriven(vehicle)) {
            return type.getDoorAnimationX(door, negate, x);
        }
        final double[] offset = jsblock$doorOffset(vehicle, openDoorways, negate, partDetails);
        return offset == null ? type.getDoorAnimationX(door, negate, x) : offset[0];
    }

    @Redirect(method = "lambda$renderNormal$25", at = @At(value = "INVOKE", target = "Lorg/mtr/mod/data/PersistentVehicleData;getInterpolatedDoorValue(Lorg/mtr/mod/resource/DoorAnimationType;DZDZ)F"), require = 0, expect = 0)
    private float jsblock$doorAnimationZ(PersistentVehicleData persistentVehicleData, DoorAnimationType type, double door, boolean negate, double doorWidth, boolean opening, boolean flashing, VehicleExtension vehicle, ObjectArrayList<ObjectDoubleImmutablePair<Box>> openDoorways, GraphicsHolder graphicsHolder, int light, ObjectIntImmutablePair<QueuedRenderLayer> renderProperties, @Coerce Object partDetails) {
        if(vehicle == null || doorXMultiplier == 0 && doorZMultiplier == 0 || !DoorAnimationHost.isDriven(vehicle)) {
            return persistentVehicleData.getInterpolatedDoorValue(type, door, negate, doorWidth, opening);
        }
        final double[] offset = jsblock$doorOffset(vehicle, openDoorways, negate, partDetails);
        return offset == null ? persistentVehicleData.getInterpolatedDoorValue(type, door, negate, doorWidth, opening) : (float) offset[1];
    }

    /**
     * MTR scales its per-part door render windows by {@code |doorValue| * 3200}
     * (elapsed ms of the fixed ramp). With a declared door duration the door
     * value ramps over that duration instead, so the scale factor must follow
     * it or the windows would open at the wrong moment.
     */
    @ModifyConstant(method = "lambda$renderNormal$25", constant = @Constant(doubleValue = 3200.0), require = 0, expect = 0)
    private double jsblock$doorWindowScale(double original, boolean flashing, VehicleExtension vehicle, ObjectArrayList<ObjectDoubleImmutablePair<Box>> openDoorways, GraphicsHolder graphicsHolder, int light, ObjectIntImmutablePair<QueuedRenderLayer> renderProperties, @Coerce Object partDetails) {
        if (vehicle == null || doorXMultiplier == 0 && doorZMultiplier == 0 || !DoorAnimationHost.isDriven(vehicle)) {
            return original;
        }
        return vehicle.persistentVehicleData.getAdjustedDoorMultiplier(vehicle.vehicleExtraData) > 0
                ? DoorAnimationTiming.openTimeOf(vehicle.vehicleExtraData)
                : DoorAnimationTiming.closeTimeOf(vehicle.vehicleExtraData);
    }

    /** Resolves the leaf MTR is drawing (multipliers + flipped + doorway) and asks the host for its {x, z}. */
    private double[] jsblock$doorOffset(VehicleExtension vehicle, ObjectArrayList<ObjectDoubleImmutablePair<Box>> openDoorways, boolean flipped, Object partDetails) {
        final Box doorway = DoorAnimationHost.doorwayOf(partDetails);
        if (doorway == null) return null;
        boolean open = false;
        double blocked = 0;
        for (int i = 0; i < openDoorways.size(); i++) {
            final ObjectDoubleImmutablePair<Box> pair = openDoorways.get(i);
            if (pair.left().equals(doorway)) {
                blocked = pair.rightDouble();
                open = true;
                break;
            }
        }
        return DoorAnimationHost.offsetFor(vehicle, doorXMultiplier, doorZMultiplier, flipped, doorway, open, blocked);
    }
}
