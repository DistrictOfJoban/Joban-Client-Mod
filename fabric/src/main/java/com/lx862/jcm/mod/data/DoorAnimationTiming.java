package com.lx862.jcm.mod.data;

import org.mtr.core.data.VehicleCar;
import org.mtr.core.data.VehicleExtraData;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Yanyang: per-vehicle door animation timings (milliseconds), COMMON code.
 *
 * <p>MTR moves every door at one fixed rate: the door value ramps 0 → 1 in
 * {@code DOOR_MOVE_TIME = 3200} ms, the server commands the doors closed
 * {@code 3200 + 1000} ms before the scheduled departure and holds the train
 * for exactly that long after the close command. With script-driven door
 * animation ({@code door_animation_type}) a pack can declare its own open /
 * close durations ({@code door_animation_time} next to it); this registry is
 * how those numbers reach every place that has to agree on them:
 *
 * <ul>
 *   <li><b>Client</b> — {@code PersistentVehicleData} ramps the door value over
 *       the declared duration (so MTR's own doorway bookkeeping, door sounds,
 *       PSD/APG doors and the {@code door.value} the script reads all line up
 *       with the custom animation), and the door-leaf render windows scale with it.</li>
 *   <li><b>Server</b> — {@code Vehicle} commands the close early enough and holds the
 *       train until the doors are <em>fully closed plus MTR's 1 s safety delay</em>,
 *       so the train only departs once the custom closing animation has finished
 *       instead of a fixed 3.2 s after the close command.</li>
 * </ul>
 *
 * <p>On a dedicated server the values arrive from clients through
 * {@code DoorAnimationTimingC2SPacket} (the resource pack with the declaration
 * lives on the client); the server clamps every value to
 * [{@link #MIN_MOVE_TIME}, {@link #MAX_MOVE_TIME}] and a vehicle without an
 * entry keeps MTR's {@link #DEFAULT_MOVE_TIME}. Thread-safe: written from the
 * client tick thread (local pack) or the server thread (packets), read on the
 * render thread, the client tick thread and the server tick thread.
 */
public final class DoorAnimationTiming {
    /** MTR's own door move time (Vehicle.DOOR_MOVE_TIME / the client ramp constant). */
    public static final int DEFAULT_MOVE_TIME = 3200;
    /** MTR's safety delay after the doors have fully closed before the train departs (Vehicle.DOOR_DELAY). */
    public static final int DEPARTURE_DELAY = 1000;
    public static final int MIN_MOVE_TIME = 200;
    public static final int MAX_MOVE_TIME = 20000;
    /** Upper bound for vehicle ids accepted from one client / kept in the registry. */
    public static final int MAX_ENTRIES = 4096;

    private static final Map<String, int[]> TIMINGS = new ConcurrentHashMap<>();

    private DoorAnimationTiming() {
    }

    public static int clamp(int millis) {
        return Math.max(MIN_MOVE_TIME, Math.min(MAX_MOVE_TIME, millis));
    }

    /** Records the open / close durations of one vehicle id (both clamped). Invalid ids are ignored. */
    public static void put(String vehicleId, int openMillis, int closeMillis) {
        if (vehicleId == null || vehicleId.isEmpty() || vehicleId.length() > 256) return;
        if (TIMINGS.size() >= MAX_ENTRIES && !TIMINGS.containsKey(vehicleId)) return;
        TIMINGS.put(vehicleId, new int[] {clamp(openMillis), clamp(closeMillis)});
    }

    public static int openTimeOf(String vehicleId) {
        final int[] timing = TIMINGS.get(vehicleId);
        return timing == null ? DEFAULT_MOVE_TIME : timing[0];
    }

    public static int closeTimeOf(String vehicleId) {
        final int[] timing = TIMINGS.get(vehicleId);
        return timing == null ? DEFAULT_MOVE_TIME : timing[1];
    }

    /** Longest opening duration over the vehicle's cars (the slowest doors define when all are open). */
    public static int openTimeOf(VehicleExtraData vehicleExtraData) {
        int result = 0;
        for (int i = 0; i < vehicleExtraData.immutableVehicleCars.size(); i++) {
            final VehicleCar car = vehicleExtraData.immutableVehicleCars.get(i);
            if (car == null) continue;
            result = Math.max(result, openTimeOf(car.getVehicleId()));
        }
        return result == 0 ? DEFAULT_MOVE_TIME : result;
    }

    /** Longest closing duration over the vehicle's cars (the train waits for the slowest doors). */
    public static int closeTimeOf(VehicleExtraData vehicleExtraData) {
        int result = 0;
        for (int i = 0; i < vehicleExtraData.immutableVehicleCars.size(); i++) {
            final VehicleCar car = vehicleExtraData.immutableVehicleCars.get(i);
            if (car == null) continue;
            result = Math.max(result, closeTimeOf(car.getVehicleId()));
        }
        return result == 0 ? DEFAULT_MOVE_TIME : result;
    }

    /** How long the server holds a vehicle after commanding the doors closed: fully closed + MTR's 1 s delay. */
    public static long departureHold(VehicleExtraData vehicleExtraData) {
        return (long) closeTimeOf(vehicleExtraData) + DEPARTURE_DELAY;
    }

    public static boolean isEmpty() {
        return TIMINGS.isEmpty();
    }

    public static void clear() {
        TIMINGS.clear();
    }
}
