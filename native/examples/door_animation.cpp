/** door_animation.cpp — script-driven train door animation (ABI 17).
 *
 *  Declared like any vehicle script and referenced from the vehicle entry
 *  through "door_animation_type" instead of scriptId:
 *
 *    "vehicles": [{ "id": "demo:kcx_cab", ...,
 *                  "door_animation_type": "demo:kcx_doors",
 *                  "door_animation_time": { "open": 2000, "close": 1400 } }],
 *    "vehicleScripts": [{
 *        "id": "demo:kcx_doors",
 *        "scriptLocations": ["demo:natives/kcx_doors"]
 *    }]
 *
 *  Every door leaf of that vehicle is then positioned by door_animation()
 *  instead of the part's built-in doorAnimationType curve. Open/close
 *  timing is therefore ours: 2.0 s to open with an ease-out, 1.4 s to close
 *  with a slight bounce, plus a plug-then-slide choreography for parts that
 *  carry a doorXMultiplier. JS twin: getDoorAnimation(ctx, state, vehicle, door).
 *
 *  "door_animation_time" is what MTR itself plans with: the client ramps the
 *  door value over that long and the server holds the train until the doors
 *  are fully closed (+ 1 s). The same numbers arrive as door.open_millis() /
 *  close_millis() — drive the motion with them, not with door_value().
 */
#include <mtr/script.hpp>
#include <algorithm>

namespace {

double clamp01(double v) { return std::max(0.0, std::min(1.0, v)); }

/* Cosine ease-in-out — the same shape MTR's STANDARD curve uses. */
double easeInOut(double t) {
    t = clamp01(t);
    return (1.0 - std::cos(3.141592653589793 * t)) / 2.0;
}

/* Ease-out cubic: fast start, gentle landing — a door that "settles" open. */
double easeOutCubic(double t) {
    t = clamp01(t);
    const double u = 1.0 - t;
    return 1.0 - u * u * u;
}

} /* namespace */

struct KcxDoorState {
    /* Example of hook-local state: count completed open/close cycles. */
    int cycles = 0;
    mtr::DoorState lastState = mtr::DoorState::CLOSED;
};

struct KcxDoors : mtr::VehicleScript<KcxDoorState> {
    static constexpr auto ID = "demo:kcx_doors";

    /* Optional: the same script may also draw (if additionally set as the
       vehicle's scriptId, which also drives render()). Kept minimal here. */
    void create(mtr::VehicleContext& ctx, KcxDoorState& state, const mtr::Vehicle& vehicle) override {
        (void)ctx; (void)state; (void)vehicle;
    }

    void door_animation(mtr::VehicleContext& ctx, KcxDoorState& state, const mtr::Vehicle& vehicle,
                        const mtr::DoorLeaf& door, mtr::DoorOffset& out) override {
        (void)ctx; (void)vehicle;

        /* Track completed cycles in our own state (per vehicle instance). */
        if (door.state() != state.lastState) {
            if (state.lastState == mtr::DoorState::CLOSING && door.state() == mtr::DoorState::CLOSED) state.cycles++;
            state.lastState = door.state();
        }

        /* The declared durations (door_animation_time) — MTR ramps its door
           value over exactly these and the server holds the train for
           close_millis() + 1 s. elapsed_millis() restarts whenever state()
           changes, so this is stable even when the doors reverse mid-way. */
        const double openMs = door.open_millis(), closeMs = door.close_millis();
        double progress;   /* 0 = closed, 1 = fully open */
        switch (door.state()) {
            case mtr::DoorState::OPENING:
                progress = easeOutCubic(door.elapsed_millis() / openMs);
                break;
            case mtr::DoorState::OPEN:
                progress = 1.0;
                break;
            case mtr::DoorState::CLOSING: {
                const double t = door.elapsed_millis() / closeMs;
                /* Slight bounce at the very end of the closing travel. */
                progress = 1.0 - easeInOut(t);
                if (t > 0.85 && t < 1.0) progress = -0.04 * std::sin((t - 0.85) / 0.15 * 3.141592653589793);
                break;
            }
            default:
                progress = 0.0;
                break;
        }

        /* Choreography: parts with a doorXMultiplier are plug doors — pop
           out along X during the first 15 % of the travel, then slide along
           Z; plain sliding parts only use Z. signed_*_multiplier() already
           carries MTR's flipped sign convention. */
        float x = 0;
        if (door.x_multiplier() != 0) {
            const double plug = door.state() == mtr::DoorState::CLOSING
                    ? std::max(0.0, (progress - 0.85) / 0.15)   /* back in last */
                    : std::min(progress / 0.15, 1.0);           /* out first  */
            x = static_cast<float>(door.signed_x_multiplier() * plug);
        }
        const float z = static_cast<float>(door.signed_z_multiplier() * progress);

        out.set = true;
        out.x = x;
        out.z = z;
    }
};

MTR_REGISTER_VEHICLE_SCRIPT(KcxDoors)
