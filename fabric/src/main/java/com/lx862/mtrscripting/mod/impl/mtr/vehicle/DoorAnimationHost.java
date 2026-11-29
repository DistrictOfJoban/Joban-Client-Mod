package com.lx862.mtrscripting.mod.impl.mtr.vehicle;

import com.lx862.jcm.mod.data.DoorAnimationTiming;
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
import com.lx862.mtrscripting.mod.network.packet.data.DoorAnimationTimingC2SPacket;
import com.lx862.mtrscripting.mod.resource.MtrScriptingResourceManager;
import com.lx862.mtrscripting.mod.resource.VehicleResourceProvider;
import org.mtr.core.data.VehicleCar;
import org.mtr.mapping.holder.Box;
import org.mtr.mapping.holder.ClientWorld;
import org.mtr.mapping.holder.MinecraftClient;
import org.mtr.mod.data.VehicleExtension;

import java.lang.reflect.Field;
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
 * pack content. The pack declares the resulting open / close durations
 * ({@code door_animation_time}) so the client door-value ramp and the
 * <em>server's departure hold</em> follow them (see {@link DoorAnimationTiming}):
 * the train only leaves once the custom closing animation has finished.
 *
 * <h2>Flow per frame (render thread)</h2>
 * <ol>
 *   <li>{@link #prepare} — once per vehicle, from RenderVehiclesMixin BEFORE
 *       anything else touches the vehicle: resolve the vehicle's door script
 *       ids (memoised per car list), track the door phase (closed / opening /
 *       open / closing + elapsed ms, the clock a custom-duration animation is
 *       driven by), clear the per-frame caches and make sure the JS door
 *       instances have run create().</li>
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
 * <p>Thread-safety: {@link #prepare}/{@link #offsetFor} run on the render
 * thread; {@link #clientTick} (world change → timing sync packet) and
 * {@link #tick} (despawn sweep) on the client tick thread; {@link #reset} on
 * reload. The two top-level tables are concurrent maps, every {@link VehicleState}
 * is owned by the render thread (the sweep only removes whole entries).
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

    /**
     * Leaf identity: part multipliers + flipped + the doorway box MTR mapped
     * the part to. Stored keys are immutable in practice; {@link #set} exists
     * for the render thread's reusable LOOKUP probe so a frame does not
     * allocate a key per door part (never store a probe).
     */
    static final class LeafKey {
        double xMultiplier;
        double zMultiplier;
        boolean flipped;
        Box doorway;
        int hash;

        LeafKey(double xMultiplier, double zMultiplier, boolean flipped, Box doorway) {
            set(xMultiplier, zMultiplier, flipped, doorway);
        }

        LeafKey set(double xMultiplier, double zMultiplier, boolean flipped, Box doorway) {
            this.xMultiplier = xMultiplier;
            this.zMultiplier = zMultiplier;
            this.flipped = flipped;
            this.doorway = doorway;
            long bits = Double.doubleToLongBits(xMultiplier) * 31 + Double.doubleToLongBits(zMultiplier);
            bits = bits * 31 + (flipped ? 1231 : 1237);
            this.hash = (int) (bits * 31 + Objects.hashCode(doorway));
            return this;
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
        volatile long lastSeen;
        /* Render-thread owned from here on. */
        VehicleExtension vehicle;
        /** Distinct door script ids of this vehicle's cars; rebuilt only when the car-id memo changes. */
        final List<String> scriptIds = new ArrayList<>(2);
        DoorIdsMemo memo;
        /** JS door instances per script id (created once; replaced when retired). */
        final Map<String, VehicleScriptInstance> jsInstances = new HashMap<>(2);
        /** Snapshot of {@link #jsInstances} values for iteration without per-frame allocation. */
        final List<VehicleScriptInstance> jsList = new ArrayList<>(2);
        boolean jsListDirty;
        /** Learned leaves; index == native leaf index. */
        final List<LeafKey> leaves = new ArrayList<>();
        final Map<LeafKey, Integer> leafIndex = new HashMap<>();
        final LeafKey probe = new LeafKey(0, 0, false, null);
        /** x,z per leaf, written by JCM_DOOR_OFFSET records, zeroed every frame. */
        float[] nativeOffsets = new float[0];
        /** Marshalled into the ABI 17 snapshot (leaves: STRIDE floats each). */
        final NativeScriptManager.VehicleDoorTable table = new NativeScriptManager.VehicleDoorTable();
        /** Per-frame JS results (leaf -> {x, z}). */
        final Map<LeafKey, double[]> frameCache = new HashMap<>();
        /** Declared door durations of this vehicle (longest over its cars). */
        int openMs = DoorAnimationTiming.DEFAULT_MOVE_TIME;
        int closeMs = DoorAnimationTiming.DEFAULT_MOVE_TIME;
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
        boolean warnedFull;
        boolean warnedScriptError;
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
        /* Longest declared door durations over the cars (DEFAULT when none). */
        int openMs = DoorAnimationTiming.DEFAULT_MOVE_TIME;
        int closeMs = DoorAnimationTiming.DEFAULT_MOVE_TIME;
        boolean timingsEmpty = true;
        volatile long lastSeen = System.nanoTime();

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

    /* Client tick: world identity for the join / world-change sync. */
    private static volatile Object lastWorldData;
    private static volatile boolean timingsDirty = true;

    /* ------------------------------------------------------------------ */
    /* Per-frame                                                           */
    /* ------------------------------------------------------------------ */

    /**
     * Once per vehicle per rendered frame, BEFORE NativeVehicleDriver renders
     * the vehicle (the native leaf table is marshalled there) and before any
     * door leaf is drawn. Cheap for every train without a door script: one
     * map probe and out.
     */
    public static void prepare(VehicleExtension vehicle) {
        if (vehicle == null) return;
        final VehicleResourceProvider provider = MtrScriptingResourceManager.vehicle;
        if (!provider.hasDoorAnimationScripts() && !provider.hasDoorAnimationTimes()) return;
        final String hexId = vehicle.getHexId();
        final DoorIdsMemo memo = doorIdsOf(vehicle);
        final String[] doorIds = memo.doorIds;
        final long now = System.nanoTime();
        VehicleState state = STATES.get(hexId);
        if (doorIds.length == 0 && memo.timingsEmpty) {
            /* The vehicle carries neither a door script nor timings (any
               more — a reload may have removed them): drop the learned leaves
               so a later re-add starts clean. Its JS instance is retired by
               the instance manager's shouldInvalidate sweep / scriptManager.reset(). */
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
        if (state.memo != memo) {
            /* Car list or pack changed: refresh the script ids and the JS instances. */
            state.memo = memo;
            state.scriptIds.clear();
            for (int i = 0; i < doorIds.length; i++) state.scriptIds.add(doorIds[i]);
            state.openMs = memo.openMs;
            state.closeMs = memo.closeMs;
            state.jsInstances.keySet().retainAll(state.scriptIds);
            state.jsListDirty = true;
            state.phaseInitialised = false;
        }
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
            /* A throwing script is reported once per door phase, not per frame. */
            state.warnedScriptError = false;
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
        table.openMillis = state.openMs;
        table.closeMillis = state.closeMs;
        table.count = Math.min(state.leaves.size(), NativeScriptManager.DOOR_MAX_LEAVES);

        /* ---- JS door instances: create() runs inline on first use so the very
           first query already sees an initialised state. ---- */
        for (int i = 0; i < doorIds.length; i++) {
            final String scriptId = doorIds[i];
            VehicleScriptInstance instance = state.jsInstances.get(scriptId);
            if (instance != null && (instance.isDisposing() || instance.shouldInvalidate())) {
                state.jsInstances.remove(scriptId);
                state.jsListDirty = true;
                instance = null;
            }
            if (instance == null) {
                final VehicleResourceProvider.VehicleScriptConfiguration config = provider.getVehicleScript(scriptId);
                if (config == null || config.parsedScript() == null) continue;
                final ParsedScript script = config.parsedScript();
                if (!script.hasDoorAnimation()) continue;
                instance = (VehicleScriptInstance) MTRContentScripting.getScriptManager()
                        .getInstanceManager().getInstance(new UniqueKey("vehicle_door", hexId, scriptId),
                                () -> new VehicleScriptInstance(new VehicleScriptContext(vehicle, scriptId, new int[0]), vehicle, script));
                if (instance == null) continue;
                state.jsInstances.put(scriptId, instance);
                state.jsListDirty = true;
            }
            if (!instance.isCreateFunctionInvoked() && !instance.isDisposing()) {
                script(instance).ensureCreatedSync(instance);
            }
        }
        if (state.jsListDirty) {
            state.jsList.clear();
            state.jsList.addAll(state.jsInstances.values());
            state.jsListDirty = false;
        }
    }

    private static ParsedScript script(VehicleScriptInstance instance) {
        return instance.getScript();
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
        final LeafKey probe = state.probe.set(xMultiplier, zMultiplier, flipped, doorway);
        Integer index = state.leafIndex.get(probe);
        if (index == null) {
            if (state.leaves.size() >= NativeScriptManager.DOOR_MAX_LEAVES) {
                if (!state.warnedFull) {
                    state.warnedFull = true;
                    MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation for vehicle {}: more than {} distinct door leaves — extra leaves keep MTR's built-in curve.", state.hexId, NativeScriptManager.DOOR_MAX_LEAVES);
                }
                return null;
            }
            index = state.leaves.size();
            final LeafKey key = new LeafKey(xMultiplier, zMultiplier, flipped, doorway);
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
        double[] offset = state.frameCache.get(probe);
        if (offset == null) {
            offset = queryJs(state, xMultiplier, zMultiplier, flipped, doorway, blocked);
            if (offset == null) {
                /* Native answer (ABI 17 JCM_DOOR_OFFSET) or closed. */
                final float[] nativeOffsets = state.nativeOffsets;
                offset = new double[] {nativeOffsets[i * 2], nativeOffsets[i * 2 + 1]};
            }
            state.frameCache.put(probe, offset);
        }
        /* MTR's blocked floor: a leaf never opens LESS than the doorway's
           blocked amount (same direct term as PersistentVehicleData). */
        final double direct = blocked * zMultiplier * (flipped ? -1 : 1);
        if (Math.abs(direct) > Math.abs(offset[1])) {
            offset = new double[] {offset[0], direct};
            state.frameCache.put(probe, offset);
        }
        return offset;
    }

    private static double[] queryJs(VehicleState state, double xMultiplier, double zMultiplier, boolean flipped, Box doorway, double blocked) {
        final List<VehicleScriptInstance> instances = state.jsList;
        if (instances.isEmpty()) return null;
        try {
            if (state.wrapper == null) {
                state.wrapper = new NTETrainWrapper(VehicleScriptContext.DataFetchMode.SKIP, state.vehicle, true);
            }
            final DoorLeaf leaf = state.scratch;
            leaf.set(xMultiplier, zMultiplier, flipped, true, blocked, state.doorValue, state.doorState, state.elapsedMs, state.deltaMs, doorway, state.openMs, state.closeMs);
            for (int i = 0; i < instances.size(); i++) {
                final VehicleScriptInstance instance = instances.get(i);
                if (!instance.isCreateFunctionInvoked() || instance.isDisposing()) continue;
                instance.setWrapperObject(state.wrapper);
                final Object result = instance.getScript().invokeDoorAnimation(instance, leaf);
                final double[] offset = parseDoorOffset(result);
                if (offset != null) return offset;
            }
        } catch (Throwable t) {
            /* Nothing from a script may escape into MTR's render loop. The
               script engine already started its own fail cooldown when it
               threw; this guard covers the host-side wrapper / parsing. */
            if (!state.warnedScriptError) {
                state.warnedScriptError = true;
                MTRScriptingModClient.LOGGER.error("[MTR Scripting via JCM] Door animation for vehicle {} failed — doors fall back to their closed position until the script recovers", state.hexId, t);
            }
        }
        return null;
    }

    /**
     * Accepted return shapes: {@code {x, z}} (either property optional),
     * {@code [x, z]}, a bare number (Z slide only), or nothing / null /
     * undefined for "no offset this frame". Runs inside a Rhino Context so
     * accessor properties / valueOf conversions are legal, and never throws.
     */
    static double[] parseDoorOffset(Object result) {
        if (result == null || result == Scriptable.NOT_FOUND || result instanceof Undefined) return null;
        Context cx = null;
        try {
            cx = Context.enter();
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
        } catch (Throwable t) {
            return null;
        } finally {
            if (cx != null) Context.exit();
        }
    }

    /* ------------------------------------------------------------------ */
    /* MTR PartDetails access (package-private class — read reflectively)  */
    /* ------------------------------------------------------------------ */

    private static volatile Field doorwayField;
    private static volatile Field flippedField;
    private static volatile boolean fieldsResolved;

    private static void resolvePartDetailsFields(Object partDetails) {
        if (fieldsResolved) return;
        try {
            final Class<?> type = partDetails.getClass();
            final Field doorway = type.getDeclaredField("doorway");
            final Field flipped = type.getDeclaredField("flipped");
            doorway.setAccessible(true);
            flipped.setAccessible(true);
            doorwayField = doorway;
            flippedField = flipped;
        } catch (Throwable t) {
            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation: MTR's ModelPropertiesPart$PartDetails has no doorway/flipped fields on this build — doors keep their built-in curve ({})", t.toString());
            doorwayField = null;
            flippedField = null;
        }
        fieldsResolved = true;
    }

    /** The doorway box MTR mapped this door part to, or null when unavailable (built-in curve). */
    public static Box doorwayOf(Object partDetails) {
        if (partDetails == null) return null;
        resolvePartDetailsFields(partDetails);
        final Field field = doorwayField;
        if (field == null) return null;
        try {
            return (Box) field.get(partDetails);
        } catch (Throwable t) {
            return null;
        }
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
    /* Lifetime / sync                                                     */
    /* ------------------------------------------------------------------ */

    private static DoorIdsMemo doorIdsOf(VehicleExtension vehicle) {
        final List<VehicleCar> cars = vehicle.vehicleExtraData.immutableVehicleCars;
        final String hexId = vehicle.getHexId();
        final DoorIdsMemo memo = MEMOS.get(hexId);
        if (memo != null && memo.matches(cars)) {
            memo.lastSeen = System.nanoTime();
            return memo;
        }
        final String[] carVehicleIds = new String[cars.size()];
        final List<String> ids = new ArrayList<>(2);
        final VehicleResourceProvider provider = MtrScriptingResourceManager.vehicle;
        int openMs = 0, closeMs = 0;
        boolean anyTiming = false;
        for (int i = 0; i < cars.size(); i++) {
            final String vehicleId = carVehicleIds[i] = cars.get(i).getVehicleId();
            final String doorScriptId = provider.getDoorAnimationScriptEntryId(vehicleId);
            if (doorScriptId != null && !doorScriptId.isEmpty() && !ids.contains(doorScriptId)) ids.add(doorScriptId);
            final int[] timing = provider.getDoorAnimationTime(vehicleId);
            if (timing != null) {
                anyTiming = true;
                openMs = Math.max(openMs, timing[0]);
                closeMs = Math.max(closeMs, timing[1]);
            }
        }
        final DoorIdsMemo fresh = new DoorIdsMemo(carVehicleIds, ids.toArray(new String[0]));
        fresh.openMs = anyTiming ? openMs : DoorAnimationTiming.DEFAULT_MOVE_TIME;
        fresh.closeMs = anyTiming ? closeMs : DoorAnimationTiming.DEFAULT_MOVE_TIME;
        fresh.timingsEmpty = !anyTiming;
        MEMOS.put(hexId, fresh);
        return fresh;
    }

    /** Per client tick (MTRContentScripting.tick): drop states of despawned vehicles. */
    public static void tick() {
        final long now = System.nanoTime();
        final VehicleResourceProvider provider = MtrScriptingResourceManager.vehicle;
        final boolean anyFeature = provider.hasDoorAnimationScripts() || provider.hasDoorAnimationTimes();
        for (Map.Entry<String, VehicleState> entry : STATES.entrySet()) {
            final VehicleState state = entry.getValue();
            if (!anyFeature || now - state.lastSeen > UNSEEN_FORGET_NANOS) STATES.remove(entry.getKey());
        }
        for (Map.Entry<String, DoorIdsMemo> entry : MEMOS.entrySet()) {
            if (now - entry.getValue().lastSeen > UNSEEN_FORGET_NANOS) MEMOS.remove(entry.getKey());
        }
    }

    /**
     * Resource reload (MtrScriptingResourceManager.reload): publish the pack's
     * {@code door_animation_time} table into the common registry (the client-side
     * door-value ramp and MTR's own Vehicle cooldown read it) and schedule the
     * sync packet to the server.
     */
    public static void publishTimings() {
        DoorAnimationTiming.clear();
        for (Map.Entry<String, int[]> entry : MtrScriptingResourceManager.vehicle.getDoorAnimationTimes().entrySet()) {
            final int[] timing = entry.getValue();
            if (timing != null && timing.length >= 2) DoorAnimationTiming.put(entry.getKey(), timing[0], timing[1]);
        }
        timingsDirty = true;
    }

    /**
     * Client tick: on world change (join / dimension switch) or after a reload,
     * hand the timing table to the server so departure waits for the doors.
     * No-op without a world or when the table is empty (the server keeps MTR's
     * default for every vehicle then).
     */
    public static void clientTick() {
        final ClientWorld world = MinecraftClient.getInstance().getWorldMapped();
        if (world == null) {
            lastWorldData = null;
            return;
        }
        final boolean worldChanged = world.data != lastWorldData;
        if (worldChanged) lastWorldData = world.data;
        if (!worldChanged && !timingsDirty) return;
        timingsDirty = false;
        if (DoorAnimationTiming.isEmpty()) return;
        try {
            final Map<String, int[]> entries = new HashMap<>();
            for (String vehicleId : MtrScriptingResourceManager.vehicle.getDoorAnimationTimes().keySet()) {
                entries.put(vehicleId, new int[] {DoorAnimationTiming.openTimeOf(vehicleId), DoorAnimationTiming.closeTimeOf(vehicleId)});
            }
            com.lx862.jcm.mod.registry.Networking.sendPacketToServer(new DoorAnimationTimingC2SPacket(entries));
        } catch (Exception e) {
            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Could not send door animation timings to the server: {}", e.getMessage());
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
