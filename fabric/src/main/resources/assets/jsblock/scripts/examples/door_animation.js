/*
 * door_animation.js — script-driven train door animation (JCM "door_animation_type").
 *
 * Declare this file as a vehicle script and reference it from the vehicle entry
 * through "door_animation_type" (NOT scriptId) in mtr_custom_resources.json:
 *
 *   "vehicles": [{
 *       "id": "demo:kcx_cab_1", "name": "KCX Cab", "color": "#AAAAAA",
 *       "door_animation_type": "demo:kcx_doors"
 *   }],
 *   "vehicleScripts": [{
 *       "id": "demo:kcx_doors",
 *       "scriptLocations": ["demo:js/door_animation.js"]
 *   }]
 *
 * From then on every door leaf of that vehicle is positioned by getDoorAnimation()
 * instead of the part's built-in doorAnimationType (STANDARD / CONSTANT / PLUG_* ...),
 * so the open/close timing is yours. C++ twin: VehicleScript::door_animation().
 */

/* Custom durations in milliseconds — NOT MTR's fixed 3.2 s ramp. */
const OPEN_MS = 2000;
const CLOSE_MS = 1400;

/* Per vehicle-instance state (separate from the scriptId instance's state). */
function create(ctx, state, vehicle) {
    state.cycles = 0;
    state.lastState = "closed";
}

/**
 * Called for every door leaf of the vehicle, every frame, synchronously on the
 * render thread (keep it cheap; results are cached per distinct leaf per frame).
 *
 * @param door  the leaf being drawn:
 *   door.xMultiplier / door.zMultiplier          raw part multipliers (model properties)
 *   door.signedXMultiplier / door.signedZMultiplier  same with MTR's flipped sign convention
 *   door.flipped                                 position definition flipped
 *   door.open                                    MTR has this doorway in its open set
 *   door.blocked                                 doorway blocked amount (0 = clear)
 *   door.doorwayMinX .. door.doorwayMaxZ          model-space doorway box (pixels)
 *   door.value                                   MTR's own 0..1 progress
 *   door.state / door.stateCode                  "closed" | "opening" | "open" | "closing"
 *   door.elapsedMs                               ms since the current state began  <-- drive timing with this
 *   door.deltaMs                                 ms since the previous frame
 * @return {x, z} model-space offsets in pixels added to the closed position
 *         (also accepted: [x, z], a bare number = Z slide, or nothing = closed).
 */
function getDoorAnimation(ctx, state, vehicle, door) {
    /* Track completed cycles in our own state. */
    if (door.state !== state.lastState) {
        if (state.lastState === "closing" && door.state === "closed") state.cycles++;
        state.lastState = door.state;
    }

    let progress = 0; // 0 = closed, 1 = fully open
    switch (door.state) {
        case "opening":
            progress = easeOutCubic(door.elapsedMs / OPEN_MS);
            break;
        case "open":
            progress = 1;
            break;
        case "closing": {
            const t = door.elapsedMs / CLOSE_MS;
            progress = 1 - easeInOut(t);
            // Slight bounce at the very end of the closing travel.
            if (t > 0.85 && t < 1) progress = -0.04 * Math.sin((t - 0.85) / 0.15 * Math.PI);
            break;
        }
    }

    /* Choreography: parts with a doorXMultiplier are plug doors — pop out along X
       during the first 15 % of the travel, then slide along Z; plain sliding
       parts only use Z. signed*Multiplier already carries MTR's flipped convention. */
    let x = 0;
    if (door.xMultiplier !== 0) {
        const plug = door.state === "closing"
            ? Math.max(0, (progress - 0.85) / 0.15)   // back in last
            : Math.min(progress / 0.15, 1);           // out first
        x = door.signedXMultiplier * plug;
    }
    const z = door.signedZMultiplier * progress;

    return { x: x, z: z };
}

/* Optional lifecycle — only driven when the script is ALSO the vehicle's scriptId. */
function render(ctx, state, vehicle) {}
function dispose(ctx, state, vehicle) {}

/* ---- easing helpers ---- */
function clamp01(v) { return Math.max(0, Math.min(1, v)); }
function easeInOut(t) { t = clamp01(t); return (1 - Math.cos(Math.PI * t)) / 2; }
function easeOutCubic(t) { t = clamp01(t); const u = 1 - t; return 1 - u * u * u; }
