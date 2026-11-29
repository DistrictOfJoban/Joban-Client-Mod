package com.lx862.mtrscripting.mod.impl.mtr.vehicle;

import com.lx862.jcm.nativeapi.NativeScriptManager;
import com.lx862.mtrscripting.core.primitive.ParsedScript;
import com.lx862.mtrscripting.core.primitive.UniqueKey;
import com.lx862.mtrscripting.lib.org.mozilla.javascript.Context;
import com.lx862.mtrscripting.lib.org.mozilla.javascript.NativeArray;
import com.lx862.mtrscripting.lib.org.mozilla.javascript.Scriptable;
import com.lx862.mtrscripting.lib.org.mozilla.javascript.ScriptableObject;
import com.lx862.mtrscripting.lib.org.mozilla.javascript.Undefined;
import com.lx862.mtrscripting.mod.MTRScriptingModClient;
import com.lx862.mtrscripting.mod.impl.mtr.MTRContentScripting;
import com.lx862.mtrscripting.mod.resource.MtrScriptingResourceManager;
import com.lx862.mtrscripting.mod.resource.VehicleResourceProvider;
import org.mtr.core.data.VehicleCar;
import org.mtr.mapping.holder.Box;
import org.mtr.mod.data.VehicleExtension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Yanyang: script-driven door animation ({@code door_animation_type}).
 *
 * <p>MTR picks a door leaf's position from a closed enum
 * ({@code DoorAnimationType}: STANDARD / CONSTANT / PLUG_* ...) with a fixed
 * 3.2 s ramp; this host lets a vehicle script own that curve instead — in
 * JavaScript ({@code getDoorAnimation(ctx, state, vehicle, door)}) or in C++
 * ({@code VehicleScript::door_animation}, native ABI 17) — so open/close
 * timing, easing, plug-then-slide choreography or per-doorway logic become
 * pack content.
 *
 * <h2>Flow per frame (render thread)</h2>
 * <ol>
 *   <li>{@link #prepare} — once per vehicle, from RenderVehiclesMixin: resolve
 *       the vehicle's door script ids (memoised per car list), track the door
 *       phase (closed / opening / open / closing + elapsed ms, the clock a
 *       custom-duration animation should be driven by), clear the per-frame
 *       caches and make sure the JS door instance has run create().</li>
 *   <li>{@code NativeVehicleDriver.renderOne} asks {@link #tableFor} for the
 *       leaf table and marshals it into the ABI 17 vehicle snapshot; the
 *       module answers with JCM_DOOR_OFFSET records, landed through
 *       {@link #applyNativeOffset} before MTR draws a single part.</li>
 *   <li>MTR's {@code ModelPropertiesPart} door rendering (mixin) calls
 *       {@link #offsetFor} for every door leaf it draws: the JS hook is
 *       queried synchronously (cached per leaf per frame), else the native
 *       answer is used; MTR's own "never open less than the blocked amount"
 *       floor is applied to whatever the script returned.</li>
 * </ol>
 *
 * <p>Leaves are LEARNED lazily: the host sees a leaf the first time MTR
 * draws it, so a native module gets it from the next frame on (one frame
 * of closed doors when a train first appears, for native scripts only).
 * JS is synchronous and has no such delay.
 *
 * <p>Thread-safety: everything runs on the render thread except
 * {@link #tick}/{@link #reset} (client tick / reload) — hence the concurrent
 * maps for the two top-level tables only.
 */
public final class DoorAnimationHost {
    /** Vehicles unseen for this long are declared despawned (same horizon as NativeVehicleDriver). */
    private static final long UNSEEN_FORGET_NANOS = 5_000_000_000L;
    private static final double[] NO_OFFSET = {0, 0};
    private static final int STRIDE = NativeScriptManager.VehicleDoorTable.STRIDE;

    private DoorAnimationHost() {
    }

    /* ------------------------------------------------------------------ */
    /* Data                                                                */
    /* ------------------------------------------------------------------ */

    /** Leaf identity: part multipliers + flipped + the doorway box MTR mapped the part to. */
    static final class LeafKey {
        final double xMultiplier;
        final double zMultiplier;
        final boolean flipped;
        final Box doorway;
        final int hash;

        LeafKey(double xMultiplier, double zMultiplier, boolean flipped, Box doorway) {
            this.xMultiplier = xMultiplier;
            this.zMultiplier = zMultiplier;
            this.flipped = flipped;
            this.doorway = doorway;
            this.hash = Objects.hash(xMultiplier, zMultiplier, flipped, doorway);
        }

        @Override
        public boolean equals(Object other) {
            if (other == this) return true;
            if (!(other instanceof LeafKey)) return false;
            final LeafKey key = (LeafKey) other;
            return flipped == key.flipped && xMultiplier == key.xMultiplier && zMultiplier == key.zMultiplier
                    && Objects.equals(doorway, key.doorway);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /** Per vehicle. Lives until the vehicle despawns or a reload. */
    static final class VehicleState {
        final String hexId;
        VehicleExtension vehicle;
        /** Distinct door script ids of this vehicle's cars. */
        final List<String> scriptIds = new ArrayList<>(2);
        /** JS door instances, one per JS door script id (native ids have no instance here). */
        final List<VehicleScriptInstance> jsInstances = new ArrayList<>(2);
        /** Learned leaves; index == native leaf index. */
        final List<LeafKey> leaves = new ArrayList<>();
        final Map<LeafKey, Integer> leafIndex = new HashMap<>();
        /** x,z per leaf, written by JCM_DOOR_OFFSET records, zeroed every frame. */
        float[] nativeOffsets = new float[0];
        /** Marshalled into the ABI 17 snapshot (leaves: STRIDE floats each). */
        final NativeScriptManager.VehicleDoorTable table = new NativeScriptManager.VehicleDoorTable();
        /** Per-frame JS results (leaf -> {x, z}). */
        final Map<LeafKey, double[]> frameCache = new HashMap<>();
        /* Door phase. */
        int doorState;
        long stateStartNanos;
        boolean phaseInitialised;
        double doorValue;
        double elapsedMs;
        double deltaMs;
        long lastFrameNanos;
        /* Lightweight wrapper for the JS hook, built lazily once per frame. */
        VehicleWrapper wrapper;
        final DoorLeaf scratch = new DoorLeaf();
        long lastSeen;
        boolean warnedFull;
        /* Diagnostic: frames prepared without the render hook ever asking
           for a leaf — the mixin redirects did not apply (MTR changed). */
        int framesPrepared;
        boolean hookSeen;
        boolean warnedNoHook;

        VehicleState(String hexId) {
            this.hexId = hexId;
        }

        void growLeafArrays() {
            final int n = leaves.size();
            nativeOffsets = Arrays.copyOf(nativeOffsets, n * 2);
            if (table.leaves.length < n * STRIDE) {
                table.leaves = Arrays.copyOf(table.leaves, Math.max(n * STRIDE, 16 * STRIDE));
            }
        }
    }

    /** Car list -> door script ids memo (rebuilt when the car vehicle ids change). */
    static final class DoorIdsMemo {
        final String[] carVehicleIds;
        final String[] doorIds;
        long lastSeen = System.nanoTime();

        DoorIdsMemo(String[] carVehicleIds, String[] doorIds) {
            this.carVehicleIds = carVehicleIds;
            this.doorIds = doorIds;
        }

        boolean matches(List<VehicleCar> cars) {
            if (carVehicleIds.length != cars.size()) return false;
            for (int i = 0; i < carVehicleIds.length; i++) {
                final String current = cars.get(i).getVehicleId();
                final String memo = carVehicleIds[i];
                if (memo != current && (memo == null || !memo.equals(current))) return false;
            }
            return true;
        }
    }

    private static final Map<String, VehicleState> STATES = new ConcurrentHashMap<>();
    private static final Map<String, DoorIdsMemo> MEMOS = new ConcurrentHashMap<>();

    /* ------------------------------------------------------------------ */
    /* Per-frame                                                           */
    /* ------------------------------------------------------------------ */

    /**
     * Once per vehicle per rendered frame, BEFORE NativeVehicleDriver renders
     * the vehicle (the native leaf table is marshalled there). Cheap for
     * every train without a door script: one map probe and out.
     */
    public static void prepare(VehicleExtension vehicle) {
        if (vehicle == null) return;
        final VehicleResourceProvider provider = MtrScriptingResourceManager.vehicle;
        if (!provider.hasDoorAnimationScripts()) return;
        final String hexId = vehicle.getHexId();
        final String[] doorIds = doorIdsOf(vehicle);
        final long now = System.nanoTime();
        VehicleState state = STATES.get(hexId);
        if (doorIds.length == 0) {
            /* The vehicle carries no door script (any more — a reload may
               have removed it): drop the learned leaves so a later re-add
               starts clean. Its JS instance is retired by the instance
               manager's shouldInvalidate sweep / scriptManager.reset(). */
            if (state != null) STATES.remove(hexId);
            return;
        }
        if (state == null) {
            state = new VehicleState(hexId);
            final VehicleState existing = STATES.putIfAbsent(hexId, state);
            if (existing != null) state = existing;
        }
        state.vehicle = vehicle;
        state.lastSeen = now;
        state.scriptIds.clear();
        for (int i = 0; i < doorIds.length; i++) state.scriptIds.add(doorIds[i]);
        if (!state.hookSeen && !state.warnedNoHook) {
            /* Count only frames in which MTR actually draws a car of this
               vehicle (ray-traced visibility) — a culled train never asks. */
            boolean visible = false;
            for (boolean carVisible : vehicle.persistentVehicleData.rayTracing) {
                if (carVisible) { visible = true; break; }
            }
            if (visible && ++state.framesPrepared >= 120) {
                state.warnedNoHook = true;
                MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation: MTR never asked for a door leaf of visible vehicle {} after 120 frames — the ModelPropertiesPart door hook did not apply on this MTR build; doors keep their built-in curve.", hexId);
            }
        }

        /* ---- door phase: the clock for custom-duration animations ----
           MTR's multiplier is +1 while opening, -1 while closing and 0 once
           the ramp saturated (fully open while dwelling, or fully closed).
           A phase change restarts elapsedMs; "open" therefore means the
           doors reached fully open, not "door value > 0 while opening". */
        final int multiplier = vehicle.persistentVehicleData.getAdjustedDoorMultiplier(vehicle.vehicleExtraData);
        final double doorValue = vehicle.persistentVehicleData.getDoorValue();
        final int newState = multiplier > 0 ? DoorLeaf.STATE_CODE_OPENING
                : multiplier < 0 ? DoorLeaf.STATE_CODE_CLOSING
                : doorValue > 0 ? DoorLeaf.STATE_CODE_OPEN : DoorLeaf.STATE_CODE_CLOSED;
        if (!state.phaseInitialised || newState != state.doorState) {
            state.doorState = newState;
            state.stateStartNanos = now;
            state.phaseInitialised = true;
        }
        state.doorValue = doorValue;
        state.elapsedMs = (now - state.stateStartNanos) / 1_000_000.0;
        /* Clamp the frame delta so a pause / loading screen does not hand
           the script a multi-second "previous frame". */
        state.deltaMs = state.lastFrameNanos == 0 ? 0 : Math.min((now - state.lastFrameNanos) / 1_000_000.0, 250.0);
        state.lastFrameNanos = now;

        /* ---- per-frame caches ---- */
        state.frameCache.clear();
        Arrays.fill(state.nativeOffsets, 0f);
        state.wrapper = null;

        /* ---- native leaf table (what the module will see this frame) ---- */
        final NativeScriptManager.VehicleDoorTable table = state.table;
        table.doorState = state.doorState;
        table.doorValue = doorValue;
        table.elapsedMillis = state.elapsedMs;
        table.frameDeltaMillis = state.deltaMs;
        table.count = Math.min(state.leaves.size(), NativeScriptManager.DOOR_MAX_LEAVES);

        /* ---- JS door instances ---- */
        state.jsInstances.clear();
        for (int i = 0; i < doorIds.length; i++) {
            final String scriptId = doorIds[i];
            final VehicleResourceProvider.VehicleScriptConfiguration config = provider.getVehicleScript(scriptId);
            if (config == null || config.parsedScript() == null) continue;
            final ParsedScript script = config.parsedScript();
            if (!script.hasDoorAnimation()) continue;
            final VehicleScriptInstance instance = (VehicleScriptInstance) MTRContentScripting.getScriptManager()
                    .getInstanceManager().getInstance(new UniqueKey("vehicle_door", hexId, scriptId),
                            () -> new VehicleScriptInstance(new VehicleScriptContext(vehicle, scriptId, new int[0]), vehicle, script));
            if (instance == null) continue;
            /* create() runs inline here (not on the executor) so the very
               first query already sees an initialised state; a throwing
               create() enters the script's fail cooldown and is retried
               every prepare() after it. */
            if (!instance.isDisposing()) script.ensureCreatedSync(instance);
            state.jsInstances.add(instance);
        }
    }

    /** Whether {@code scriptId} is one of this vehicle's door_animation_type scripts. */
    public static boolean isDoorScript(String vehicleHexId, String scriptId) {
        final VehicleState state = STATES.get(vehicleHexId);
        return state != null && scriptId != null && state.scriptIds.contains(scriptId);
    }

    /** Whether this vehicle's doors are script-driven (fast path for the render mixin). */
    public static boolean isDriven(VehicleExtension vehicle) {
        return !STATES.isEmpty() && STATES.containsKey(vehicle.getHexId());
    }

    /**
     * The door offset for one leaf MTR is about to draw.
     *
     * @return {@code null} when the vehicle is NOT script-driven (the caller
     *         keeps MTR's built-in curve); otherwise {@code {x, z}} model-space
     *         offsets in pixels — {@code {0, 0}} when the doorway is closed
     *         or the script gave no answer this frame.
     */
    public static double[] offsetFor(VehicleExtension vehicle, double xMultiplier, double zMultiplier,
                                     boolean flipped, Box doorway, boolean doorOpen, double blocked) {
        final VehicleState state = STATES.get(vehicle.getHexId());
        if (state == null) return null;
        state.hookSeen = true;
        return offsetFor(state, xMultiplier, zMultiplier, flipped, doorway, doorOpen, blocked);
    }

    private static double[] offsetFor(VehicleState state, double xMultiplier, double zMultiplier,
                                      boolean flipped, Box doorway, boolean doorOpen, double blocked) {
        final LeafKey key = new LeafKey(xMultiplier, zMultiplier, flipped, doorway);
        Integer index = state.leafIndex.get(key);
        if (index == null) {
            if (state.leaves.size() >= NativeScriptManager.DOOR_MAX_LEAVES) {
                if (!state.warnedFull) {
                    state.warnedFull = true;
                    MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation for vehicle {}: more than {} distinct door leaves — extra leaves keep MTR's built-in curve.", state.hexId, NativeScriptManager.DOOR_MAX_LEAVES);
                }
                return null;
            }
            index = state.leaves.size();
            state.leaves.add(key);
            state.leafIndex.put(key, index);
            state.growLeafArrays();
        }
        final int i = index;
        /* Publish the leaf's dynamic fields for the native table (seen by the module next frame). */
        final float[] leaves = state.table.leaves;
        final int base = i * STRIDE;
        leaves[base] = (float) xMultiplier;
        leaves[base + 1] = (float) zMultiplier;
        leaves[base + 2] = (float) blocked;
        leaves[base + 3] = flipped ? 1 : 0;
        leaves[base + 4] = doorOpen ? 1 : 0;
        leaves[base + 5] = 0;
        if (doorway != null) {
            leaves[base + 6] = (float) doorway.getMinXMapped();
            leaves[base + 7] = (float) doorway.getMinYMapped();
            leaves[base + 8] = (float) doorway.getMinZMapped();
            leaves[base + 9] = (float) doorway.getMaxXMapped();
            leaves[base + 10] = (float) doorway.getMaxYMapped();
            leaves[base + 11] = (float) doorway.getMaxZMapped();
        }

        if (!doorOpen) {
            /* MTR does not consider this doorway open: closed position,
               exactly like every built-in type. */
            return NO_OFFSET;
        }
        double[] offset = state.frameCache.get(key);
        if (offset == null) {
            offset = queryJs(state, key, blocked);
            if (offset == null) {
                /* Native answer (ABI 17 JCM_DOOR_OFFSET) or closed. */
                final float[] nativeOffsets = state.nativeOffsets;
                offset = new double[] {nativeOffsets[i * 2], nativeOffsets[i * 2 + 1]};
            }
            state.frameCache.put(key, offset);
        }
        /* MTR's blocked floor: a leaf never opens LESS than the doorway's
           blocked amount (same direct term as PersistentVehicleData). */
        final double direct = blocked * zMultiplier * (flipped ? -1 : 1);
        if (Math.abs(direct) > Math.abs(offset[1])) {
            offset = new double[] {offset[0], direct};
            state.frameCache.put(key, offset);
        }
        return offset;
    }

    private static double[] queryJs(VehicleState state, LeafKey key, double blocked) {
        final List<VehicleScriptInstance> instances = state.jsInstances;
        if (instances.isEmpty()) return null;
        if (state.wrapper == null) {
            try {
                state.wrapper = new NTETrainWrapper(VehicleScriptContext.DataFetchMode.SKIP, state.vehicle, true);
            } catch (Throwable t) {
                MTRScriptingModClient.LOGGER.error("[MTR Scripting via JCM] Door animation: failed to build the vehicle wrapper for {}", state.hexId, t);
                return null;
            }
        }
        final DoorLeaf leaf = state.scratch;
        leaf.set(key.xMultiplier, key.zMultiplier, key.flipped, true, blocked, state.doorValue, state.doorState, state.elapsedMs, state.deltaMs, key.doorway);
        for (int i = 0; i < instances.size(); i++) {
            final VehicleScriptInstance instance = instances.get(i);
            final ParsedScript script = instance.getScript();
            if (!instance.isCreateFunctionInvoked() || instance.isDisposing()) continue;
            instance.setWrapperObject(state.wrapper);
            final Object result = script.invokeDoorAnimation(instance, leaf);
            final double[] offset = parseDoorOffset(result);
            if (offset != null) return offset;
        }
        return null;
    }

    /**
     * Accepted return shapes: {@code {x, z}} (either property optional),
     * {@code [x, z]}, a bare number (Z slide only), or nothing / null /
     * undefined for "no offset this frame".
     */
    static double[] parseDoorOffset(Object result) {
        if (result == null || result == Scriptable.NOT_FOUND || result instanceof Undefined) return null;
        double x = 0, z = 0;
        boolean any = false;
        if (result instanceof NativeArray) {
            final NativeArray array = (NativeArray) result;
            if (array.size() > 0) {
                x = Context.toNumber(ScriptableObject.getProperty(array, 0));
                any = true;
            }
            if (array.size() > 1) {
                z = Context.toNumber(ScriptableObject.getProperty(array, 1));
                any = true;
            }
        } else if (result instanceof Scriptable) {
            final Scriptable object = (Scriptable) result;
            final Object xValue = ScriptableObject.getProperty(object, "x");
            final Object zValue = ScriptableObject.getProperty(object, "z");
            if (xValue instanceof Number) { x = ((Number) xValue).doubleValue(); any = true; }
            if (zValue instanceof Number) { z = ((Number) zValue).doubleValue(); any = true; }
        } else if (result instanceof Number) {
            z = ((Number) result).doubleValue();
            any = true;
        }
        if (!any) return null;
        if (Double.isNaN(x) || Double.isInfinite(x)) x = 0;
        if (Double.isNaN(z) || Double.isInfinite(z)) z = 0;
        return new double[] {x, z};
    }

    /* ------------------------------------------------------------------ */
    /* Native side                                                         */
    /* ------------------------------------------------------------------ */

    /**
     * The leaf table to marshal into this vehicle's ABI 17 snapshot, or null
     * when the vehicle has no script-driven doors (or no leaf seen yet).
     */
    public static NativeScriptManager.VehicleDoorTable tableFor(String vehicleHexId) {
        final VehicleState state = STATES.get(vehicleHexId);
        return state == null || state.leaves.isEmpty() ? null : state.table;
    }

    /** A JCM_DOOR_OFFSET record from a native module (NativeVehicleDriver.applyFrame). */
    public static void applyNativeOffset(String vehicleHexId, int leafIndex, float x, float z) {
        final VehicleState state = STATES.get(vehicleHexId);
        if (state == null || leafIndex < 0 || leafIndex >= state.leaves.size()) return;
        final float[] offsets = state.nativeOffsets;
        if (leafIndex * 2 + 1 >= offsets.length) return;
        if (Float.isNaN(x) || Float.isInfinite(x)) x = 0;
        if (Float.isNaN(z) || Float.isInfinite(z)) z = 0;
        offsets[leafIndex * 2] = x;
        offsets[leafIndex * 2 + 1] = z;
    }

    /* ------------------------------------------------------------------ */
    /* Lifetime                                                            */
    /* ------------------------------------------------------------------ */

    private static String[] doorIdsOf(VehicleExtension vehicle) {
        final List<VehicleCar> cars = vehicle.vehicleExtraData.immutableVehicleCars;
        final String hexId = vehicle.getHexId();
        final DoorIdsMemo memo = MEMOS.get(hexId);
        if (memo != null && memo.matches(cars)) {
            memo.lastSeen = System.nanoTime();
            return memo.doorIds;
        }
        final String[] carVehicleIds = new String[cars.size()];
        final List<String> ids = new ArrayList<>(2);
        for (int i = 0; i < cars.size(); i++) {
            final String vehicleId = carVehicleIds[i] = cars.get(i).getVehicleId();
            final String doorScriptId = MtrScriptingResourceManager.vehicle.getDoorAnimationScriptEntryId(vehicleId);
            if (doorScriptId == null || doorScriptId.isEmpty() || ids.contains(doorScriptId)) continue;
            ids.add(doorScriptId);
        }
        final DoorIdsMemo fresh = new DoorIdsMemo(carVehicleIds, ids.toArray(new String[0]));
        MEMOS.put(hexId, fresh);
        return fresh.doorIds;
    }

    /** Per client tick (NativeVehicleDriver.tick): drop states of despawned vehicles. */
    public static void tick() {
        final long now = System.nanoTime();
        boolean anyDoorScripts = MtrScriptingResourceManager.vehicle.hasDoorAnimationScripts();
        for (Map.Entry<String, VehicleState> entry : STATES.entrySet()) {
            if (!anyDoorScripts || now - entry.getValue().lastSeen > UNSEEN_FORGET_NANOS) STATES.remove(entry.getKey());
        }
        for (Map.Entry<String, DoorIdsMemo> entry : MEMOS.entrySet()) {
            if (now - entry.getValue().lastSeen > UNSEEN_FORGET_NANOS) MEMOS.remove(entry.getKey());
        }
    }

    /** Resource reload (NativeVehicleDriver.reset). */
    public static void reset() {
        STATES.clear();
        MEMOS.clear();
    }

    /** Diagnostic: number of vehicles currently driven by a door script. */
    public static int trackedVehicles() {
        return STATES.size();
    }
}
