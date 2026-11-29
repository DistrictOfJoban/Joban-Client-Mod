/**
 * vehicle.hpp — typed wrapper over JcmVehicleSnapshot.
 *
 * Mirrors the JS objects exposed to vehicle scripts:
 *   com.lx862.mtrscripting.mod.impl.mtr.vehicle.VehicleWrapper
 *   + NTETrainWrapper (legacy getters)
 * Every JS getter has a same-named C++ accessor, reading from the
 * flat snapshot instead of crossing into the JVM per call.
 */
#pragma once

#include "mtr_native.h"
#include <cstring>
#include <stdexcept>
#include "frame.hpp"
#include "matrices.hpp"
#include "util.hpp"

namespace mtr {

enum class TransportMode : int32_t { UNKNOWN=-1, TRAIN=0, BOAT=1, CABLE_CAR=2, AIRPLANE=3 };

/*
 * Transport type ids (ABI 9) — the same vocabulary the JS wrapper's
 * getTransportType() returns, so scripts can compare identically on both
 * sides. Base modes are the lowercase enum names; the MAGIC MTR Addon
 * contributes additional route types for TRAIN routes.
 */
namespace transport_type {
    constexpr const char* TRAIN = "train";
    constexpr const char* BOAT = "boat";
    constexpr const char* CABLE_CAR = "cable_car";
    constexpr const char* AIRPLANE = "airplane";
    constexpr const char* UNKNOWN = "unknown";
    /* MAGIC MTR Addon (org.justnoone.jme) route type overrides. */
    constexpr const char* TRAIN_NORMAL = "train_normal";
    constexpr const char* TRAIN_LIGHT_RAIL = "train_light_rail";
    constexpr const char* TRAIN_HIGH_SPEED = "train_high_speed";
    constexpr const char* TRAIN_METRO = "train_metro";
    constexpr const char* TRAIN_BUS = "train_bus";
    constexpr const char* TRAIN_TRAM = "train_tram";
    constexpr const char* TRAIN_SBAHN = "train_sbahn";
}

/*
 * Door-opening direction ids (ABI 11) — the exact strings the JS wrapper's
 * getDirectionOfDoorOpening() returns, so scripts compare identically on
 * both sides. "left"/"right" are relative to the vehicle head (bogie-1
 * end); "all" means both sides open (e.g. an island or double-sided
 * platform); "not" means no door will open at the platform being served
 * or predicted next.
 */
namespace door_direction {
    constexpr const char* NOT = "not";
    constexpr const char* LEFT = "left";
    constexpr const char* RIGHT = "right";
    constexpr const char* ALL = "all";
}

/*
 * Door phase ids (ABI 17) — the exact strings the JS DoorLeaf getState()
 * returns for the script-driven door animation hook, so scripts compare
 * identically on both sides:
 *   "closed"  — fully closed (or never opened)
 *   "opening" — doors commanded open, MTR's ramp in progress
 *   "open"    — fully open / dwelling (or held mid-way by a block)
 *   "closing" — doors commanded closed, ramp in progress
 * elapsed_millis() restarts on every change, which is the clock a
 * custom-duration animation is driven by.
 */
namespace door_state {
    constexpr const char* CLOSED = "closed";
    constexpr const char* OPENING = "opening";
    constexpr const char* OPEN = "open";
    constexpr const char* CLOSING = "closing";
}

/* Typed form of JcmDoorLeafTable.door_state (values documented in mtr_native.h). */
enum class DoorState : int32_t {
    CLOSED  = 0,
    OPENING = 1,
    OPEN    = 2,
    CLOSING = 3
};

/*
 * Stop status ids (ABI 14) — the FangSu (方速) addon's 暂缓开通 /
 * RouteStopStatus model, as the lowercase strings a C++ script compares
 * against (same convention as transport_type / door_direction):
 *   "normal"   — the train stops here (also the value WITHOUT FangSu
 *                installed: the API degrades to the non-deferred answers)
 *   "disabled" — the station is in deferred-opening state (暂缓开通) or the
 *                platform is crossed out; trains pass through
 *   "skipped"  — the train takes the station's passing/越行 track
 * Note: on the VEHICLE snapshot FangSu's own server-side integration
 * filters non-normal stops out of the synced stop lists, so vehicle
 * scripts mostly see "normal"; the PSD route-strip stop lists are not
 * filtered and carry live statuses.
 */
namespace stop_status {
    constexpr const char* NORMAL = "normal";
    constexpr const char* DISABLED = "disabled";
    constexpr const char* SKIPPED = "skipped";
}

/* Typed form of JcmStop.stop_status (values documented in mtr_native.h). */
enum class StopStatus : uint8_t {
    NORMAL   = 0,
    DISABLED = 1,
    SKIPPED  = 2
};

/* Typed form of JcmVehicleSnapshot.door_direction (values match
   MtrDoorDirection in mtr_native.h). */
enum class DoorDirection : uint8_t {
    NOT   = 0,
    LEFT  = 1,
    RIGHT = 2,
    ALL   = 3
};

/*
 * Signal state ids (ABI 16) — the NTE-style signal extension point. The
 * host's NativeSignalState registry is fed by signal mods (mtr-nte
 * bridges and friends); without any provider every vehicle reports
 * "unknown", which is also the pre-ABI-16 answer. Scripts use it for
 * PIDS "train held at signal" notices or headlight logic.
 */
namespace signal_state {
    constexpr const char* UNKNOWN = "unknown";
    constexpr const char* CLEAR = "clear";
    constexpr const char* CAUTION = "caution";
    constexpr const char* DANGER = "danger";
}

/* Typed form of JcmVehicleSnapshot.signal_state (values documented in
   mtr_native.h). */
enum class SignalState : uint8_t {
    UNKNOWN = 0,
    CLEAR   = 1,
    CAUTION = 2,
    DANGER  = 3
};

/*
 * FangSu service flag bits (ABI 16) — shared by the vehicle
 * service_flags byte, the arrival flags byte and the PSD route flags
 * byte. "express" mirrors FangSu's ServiceStop.express (the 快车 service
 * that overtakes non-express stations via the 越行 bypass tracks);
 * "hidden_route" marks a route that only exists in FangSu's
 * hidden-route client cache (Route.getHidden). Both read false without
 * the FangSu addon.
 */
namespace service_flags {
    constexpr uint8_t EXPRESS = MTR_ARRIVAL_FLAG_EXPRESS;
    constexpr uint8_t HIDDEN_ROUTE = MTR_ARRIVAL_FLAG_HIDDEN_ROUTE;
}

class Stop {
public:
    Stop(const JcmVehicleSnapshot* snap, const JcmStop* stop)
        : snap_(snap), stop_(stop) {}

    StrView name() const { return pool(stop_->name_offset, stop_->name_len); }
    StrView destination_name() const { return pool(stop_->destination_offset, stop_->destination_len); }

    /* customDestination: null when unset (mirrors @ValueNullable). */
    bool has_custom_destination() const { return stop_->custom_destination_offset >= 0; }
    StrView custom_destination() const {
        return pool(stop_->custom_destination_offset, stop_->custom_destination_len);
    }

    double distance() const { return stop_->distance; }
    double dwell_time_millis() const { return stop_->dwell_time_millis; }
    int64_t route_id() const { return stop_->route_id; }
    int64_t station_id() const { return stop_->station_id; }
    int64_t platform_id() const { return stop_->platform_id; }
    bool is_route_switchover() const { return stop_->is_route_switchover != 0; }
    /* v5: this stop's route CircularState (JS: stop.route.getCircularState()).
       0 NONE, 1 CLOCKWISE, 2 ANTICLOCKWISE. */
    uint8_t route_circular_state() const { return stop_->route_circular_state; }

    /* ---- v14 (ABI 14): FangSu 暂缓开通 / RouteStopStatus ---- */

    /* Typed stop status; StopStatus::NORMAL for every stop when the
       FangSu addon is not installed. */
    StopStatus stopStatus() const { return static_cast<StopStatus>(stop_->stop_status); }

    /* String form — compare with the mtr::stop_status constants:
       "normal" / "disabled" / "skipped". */
    StrView getStopStatus() const {
        switch (stop_->stop_status) {
            case 1: return make_view(stop_status::DISABLED, 8);
            case 2: return make_view(stop_status::SKIPPED, 7);
            default: return make_view(stop_status::NORMAL, 6);
        }
    }

    /* 1 when this stop's STATION carries FangSu's 暂缓开通 (deferred
       opening) flag — the station-level cause behind DISABLED. Always
       false without FangSu. */
    bool isStationDeferred() const { return stop_->station_deferred != 0; }

    /* Display convenience: true when this stop is not served normally —
       stopStatus() != NORMAL (disabled or skipped) OR the station is
       deferred. Equivalent to how FangSu's own displays decide to strike
       a stop through. */
    bool isDeferredStop() const {
        return stop_->stop_status != 0 || stop_->station_deferred != 0;
    }

    int32_t interchange_count() const { return stop_->interchange_count; }
    /* i-th interchange: { color, name } (mirrors Stop.RouteInterchange). */
    struct Interchange {
        int32_t color;
        StrView name;
        int32_t transport_mode;
        /* ABI 9: canonical transport type id; empty when unresolved. */
        StrView type;
        TransportMode getTransportMode() const { return static_cast<TransportMode>(transport_mode); }
        /*
         * Canonical type id: a base mode ("train", "boat", "cable_car",
         * "airplane") or a MAGIC MTR Addon route type ("train_metro",
         * "train_high_speed", ...). Same string as the JS side's
         * RouteInterchange.getTransportType(). Empty view when the host
         * could not resolve a type (older server data).
         */
        StrView getTransportType() const { return type; }
    };
    Interchange interchange(int32_t i) const {
        if (i < 0 || i >= stop_->interchange_count) throw std::out_of_range("Stop interchange index");
        /* interchanges are stored in the snapshot blob at interchange_offset. */
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        const JcmInterchange* ic = reinterpret_cast<const JcmInterchange*>(base + stop_->interchange_offset) + i;
        Interchange out;
        out.color = ic->color;
        out.transport_mode = ic->transport_mode;
        out.name = pool(ic->route_name_offset, ic->route_name_len);
        out.type = pool(ic->type_offset, ic->type_len);
        return out;
    }

    /* ---- v3: station exits (JS: station.getExits() -> Exit). ---- */
    int32_t exit_count() const { return stop_->exit_count; }
    struct Exit {
        StrView name;                 /* e.g. "A" */
        int32_t destination_count;
        /* j-th destination landmark string (JS: getDestinations().get(j)). */
        StrView destination(int32_t j) const {
            if (j < 0 || j >= destination_count) throw std::out_of_range("Exit destination index");
            const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
            const JcmStrRef* refs = reinterpret_cast<const JcmStrRef*>(base + destination_offset);
            return make_view(reinterpret_cast<const char*>(base + refs[j].offset), refs[j].len);
        }
        /* internal: snapshot-relative wiring, set by Stop::exit() */
        const JcmVehicleSnapshot* snap_ = nullptr;
        int32_t destination_offset = 0;
    };
    Exit exit(int32_t i) const {
        if (i < 0 || i >= stop_->exit_count) throw std::out_of_range("Stop exit index");
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        const JcmExit* ex = reinterpret_cast<const JcmExit*>(base + stop_->exit_offset) + i;
        Exit out;
        out.name = pool(ex->name_offset, ex->name_len);
        out.destination_count = ex->destination_count;
        out.snap_ = snap_;
        out.destination_offset = ex->destination_offset;
        return out;
    }

private:
    StrView pool(int32_t offset, int32_t len) const {
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        return make_view(reinterpret_cast<const char*>(base + offset), len);
    }

    const JcmVehicleSnapshot* snap_;
    const JcmStop* stop_;
};

class StopList {
public:
    StopList(const JcmVehicleSnapshot* snap, int32_t count, int32_t offset)
        : snap_(snap), count_(count), offset_(offset) {}

    int32_t size() const { return count_; }
    bool empty() const { return count_ == 0; }

    Stop at(int32_t i) const {
        if (i < 0 || i >= count_) throw std::out_of_range("StopList index");
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        const JcmStop* arr = reinterpret_cast<const JcmStop*>(base + offset_);
        return Stop(snap_, arr + i);
    }

    Stop operator[](int32_t i) const { return at(i); }

    /* Mirrors VehicleWrapper.getNextStopIndex(stops, 0.5) — precomputed
       by the host into snapshot.next_stop_index for this-route stops;
       for other lists we recompute the same loop. */
    int32_t next_stop_index(double rail_progress, double overrun_tolerance = 0.5) const {
        int32_t idx = 0;
        for (int32_t i = 0; i < count_; i++) {
            if (at(i).distance() < 0) return count_; /* distance unavailable */
            if (rail_progress > at(i).distance() + overrun_tolerance) idx = i + 1;
            else break;
        }
        return idx;
    }

private:
    const JcmVehicleSnapshot* snap_;
    int32_t count_, offset_;
};

class Car {
public:
    Car(const JcmVehicleSnapshot* snap, const JcmCar* car)
        : snap_(snap), car_(car) {}

    float length() const { return car_->length; }
    float width() const { return car_->width; }
    bool left_door_open() const { return car_->left_door_open != 0; }
    bool right_door_open() const { return car_->right_door_open != 0; }
    bool rendered() const { return car_->rendered != 0; }
    StrView vehicle_type() const {
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        return make_view(reinterpret_cast<const char*>(base + car_->vehicle_type_offset),
                         car_->vehicle_type_len);
    }

private:
    const JcmVehicleSnapshot* snap_;
    const JcmCar* car_;
};

/**
 * Vehicle — mirrors VehicleWrapper + NTETrainWrapper as seen by JS.
 * All accessors are trivial reads into the snapshot (no JNI, no
 * reflection, no boxing — this is the whole performance story).
 *
 * Named Vehicle after MTR 4's scripting terminology (vehicleScripts /
 * VehicleWrapper). The MTR 3-era name `mtr::Train` is kept as an alias
 * below so modules written against older SDK revisions keep compiling.
 */
class Vehicle {
public:
    explicit Vehicle(const JcmVehicleSnapshot* snap) : snap_(snap) {}

    int64_t id() const { return snap_->vehicle_id; }
    int64_t siding_id() const { return snap_->siding_id; }
    int64_t this_route_id() const { return snap_->this_route_id; }
    int64_t departure_index() const { return snap_->departure_index; }
    int32_t car_count() const { return snap_->car_count; }

    double speed_kmh() const { return snap_->speed_kmh; }
    double speed_ms() const { return snap_->speed_ms; }
    double rail_progress() const { return snap_->rail_progress; }
    double rail_progress(int32_t car) const {
        double p = snap_->rail_progress;
        if (car_count() == 0) return p; /* car(-1) used to read off the blob */
        const Car c = this->car(car < 0 ? 0 : (car < car_count() ? car : car_count() - 1));
        return p - static_cast<double>(c.length()) * car;
    }
    double door_value() const { return snap_->door_value; }
    int32_t notch_level() const { return snap_->notch_level; }
    double notch_position() const { return static_cast<double>(snap_->notch_level) / 5.0; }

    bool reversed() const { return snap_->reversed != 0; }
    bool on_route() const { return snap_->on_route != 0; }
    bool door_opening() const { return snap_->door_opening != 0; }
    bool currently_manual() const { return snap_->currently_manual != 0; }
    bool manual_allowed() const { return snap_->manual_allowed != 0; }
    bool client_player_riding() const { return snap_->client_player_riding != 0; }
    bool rendered() const { return snap_->any_car_rendered != 0; }

    double total_dwell_time_millis() const { return snap_->total_dwell_time_millis; }
    double elapsed_dwell_time_millis() const { return snap_->elapsed_dwell_time_millis; }

    /* Timing (mirrors Date.now()/game tick helpers available to JS). */
    int64_t game_time_millis() const { return snap_->game_time_millis; }
    int64_t in_game_time() const { return snap_->in_game_time; }

    /* ---- v15 (ABI 15): weather (JS: vehicle.getWeather()) ---- */

    /* Typed weather state; CLEAR when no client world is loaded. */
    Weather weather() const { return static_cast<Weather>(snap_->weather); }

    /* String form — compare with the mtr::weather constants:
       "clear" / "rain" / "thunder". Same value VehicleWrapper.getWeather()
       returns to JS scripts, so both sides share layout logic. */
    StrView getWeather() const { return weather_name(snap_->weather); }

    /* ---- v16 (ABI 16): FangSu service flags ---- */

    /* True when the vehicle's next stop is a FangSu ServiceStop express
       service (快车 — it overtakes non-express stations). Always false
       without the FangSu addon. */
    bool isExpressService() const { return (snap_->service_flags & MTR_ARRIVAL_FLAG_EXPRESS) != 0; }

    /* True when the vehicle's current route only exists in FangSu's
       hidden-route client cache. Always false without FangSu. */
    bool isHiddenRoute() const { return (snap_->service_flags & MTR_ARRIVAL_FLAG_HIDDEN_ROUTE) != 0; }

    /* Raw service flag byte (mtr::service_flags bit values). */
    uint8_t serviceFlags() const { return snap_->service_flags; }

    /* ---- v16 (ABI 16): signal state (NTE-style extension) ---- */

    /* Typed signal state ahead of the vehicle; SignalState::UNKNOWN
       when no signal provider pushed a state. */
    SignalState signalState() const { return static_cast<SignalState>(snap_->signal_state); }

    /* String form — compare with the mtr::signal_state constants:
       "unknown" / "clear" / "caution" / "danger". */
    StrView getSignalState() const {
        switch (snap_->signal_state) {
            case 1: return make_view(signal_state::CLEAR, 5);
            case 2: return make_view(signal_state::CAUTION, 7);
            case 3: return make_view(signal_state::DANGER, 6);
            default: return make_view(signal_state::UNKNOWN, 7);
        }
    }

    Car car(int32_t i) const {
        if (i < 0 || i >= snap_->car_count) throw std::out_of_range("Vehicle car index");
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        const JcmCar* arr = reinterpret_cast<const JcmCar*>(base + snap_->car_offset);
        return Car(snap_, arr + i);
    }

    StopList stops() const { return StopList(snap_, snap_->stop_count, snap_->stop_offset); }              /* getStops / getAllPlatforms */
    StopList this_route_stops() const { return StopList(snap_, snap_->this_route_stop_count, snap_->this_route_stop_offset); } /* getThisRouteStops */
    StopList next_route_stops() const { return StopList(snap_, snap_->next_route_stop_count, snap_->next_route_stop_offset); } /* getNextRouteStops */

    /* Precomputed next stop index for this route (host-side, mirrors
       vehicleWrapper.getNextStopIndex(...) in the JS hot path). */
    int32_t next_stop_index() const { return snap_->next_stop_index; }

    /* v2: current-route identity (JS: thisRouteStops.get(0).route.*). */
    StrView route_name() const {
        return pool(snap_->route_name_offset, snap_->route_name_len);
    }
    uint32_t route_color() const {
        return static_cast<uint32_t>(snap_->route_color);
    }
    /* 0 = NONE, 1 = CLOCKWISE, 2 = ANTICLOCKWISE (Route.CircularState). */
    uint8_t circular_state() const { return snap_->circular_state; }
    bool circular() const { return snap_->circular_state != 0; }

    /* v9: the vehicle's transport mode (JS: vehicle.getTransportMode()).
       Covers the four base modes — see the TransportMode enum. */
    TransportMode getTransportMode() const { return static_cast<TransportMode>(snap_->transport_mode); }

    /*
     * v9: the vehicle's canonical transport TYPE id (JS:
     * vehicle.getTransportType()). Returns the base mode as a lowercase id
     * ("train", "boat", "cable_car", "airplane") — or, when the MAGIC MTR
     * Addon assigns the vehicle's current route an extended type, that id
     * instead ("train_metro", "train_light_rail", "train_high_speed",
     * "train_bus", "train_tram", "train_sbahn", "train_normal"). Compare
     * with the mtr::transport_type constants; empty view when unresolved.
     */
    StrView getTransportType() const {
        return pool(snap_->vehicle_type_offset, snap_->vehicle_type_len);
    }

    /*
     * v11: which side(s) of the vehicle the doors can open on (JS:
     * vehicle.getDirectionOfDoorOpening()). While the vehicle dwells at a
     * platform the value is reported the same regardless of the current
     * door phase; while running on the mainline it PREDICTS the next stop
     * by laying the vehicle out at its stopping point and scanning the
     * world blocks there. Left/right are relative to the vehicle head
     * (bogie-1 end) — unaffected by travel direction or reversing. Never
     * affects which doors MTR actually opens.
     */
    DoorDirection doorDirection() const {
        return static_cast<DoorDirection>(snap_->door_direction);
    }

    /* String form of doorDirection(): "not" / "left" / "right" / "all" —
       compare with the mtr::door_direction constants. */
    StrView getDirectionOfDoorOpening() const {
        switch (snap_->door_direction) {
            case 1: return make_view(door_direction::LEFT, 4);
            case 2: return make_view(door_direction::RIGHT, 5);
            case 3: return make_view(door_direction::ALL, 3);
            default: return make_view(door_direction::NOT, 3);
        }
    }

    /* v2: siding name (JS: vehicle.getSiding().getName()). */
    StrView siding_name() const {
        return pool(snap_->siding_name_offset, snap_->siding_name_len);
    }

    const JcmVehicleSnapshot& raw() const { return *snap_; }

private:
    StrView pool(int32_t offset, int32_t len) const {
        const uint8_t* base = reinterpret_cast<const uint8_t*>(snap_);
        return make_view(reinterpret_cast<const char*>(base + offset), len);
    }

    const JcmVehicleSnapshot* snap_;
};

/* MTR 3-era name for the vehicle snapshot wrapper — kept for source
   compatibility with modules written against older SDK revisions. */
using Train = Vehicle;

/**
 * ABI 17: one door leaf of the vehicle, as seen by the script-driven door
 * animation hook (VehicleScript::door_animation; JS getDoorAnimation).
 * Mirrors the JS DoorLeaf bean property for property.
 *
 * A leaf is one door model part as MTR draws it for a position definition:
 * the part's doorXMultiplier / doorZMultiplier, whether the definition is
 * flipped, and the doorway box MTR mapped the part to. The same leaf
 * recurs for every car of the vehicle, exactly like MTR's own
 * DoorAnimationType curve is shared by all cars.
 */
class DoorLeaf {
public:
    DoorLeaf(const JcmDoorLeafTable* table, const JcmDoorLeaf* leaf)
        : table_(table), leaf_(leaf) {}

    int32_t index() const { return static_cast<int32_t>(leaf_ - (reinterpret_cast<const JcmDoorLeaf*>(table_ + 1))); }

    /* ---- identity ---- */

    /* The part's doorXMultiplier (model properties), raw value. */
    float x_multiplier() const { return leaf_->x_multiplier; }
    /* The part's doorZMultiplier (model properties), raw value. */
    float z_multiplier() const { return leaf_->z_multiplier; }
    /* xMultiplier with MTR's sign convention applied (flipped ? -x : x). */
    float signed_x_multiplier() const { return flipped() ? -leaf_->x_multiplier : leaf_->x_multiplier; }
    /* zMultiplier with MTR's sign convention applied (flipped ? -z : z). */
    float signed_z_multiplier() const { return flipped() ? -leaf_->z_multiplier : leaf_->z_multiplier; }
    /* Whether the position definition this leaf is drawn for is flipped. */
    bool flipped() const { return leaf_->flipped != 0; }

    /* ---- doorway ---- */

    /* True when MTR has this doorway in its open set this frame. When
       false the host draws the leaf at its closed position and the
       answer is not consulted — a script cannot force a door open. */
    bool open() const { return leaf_->open != 0; }
    /* How far the doorway is blocked by an obstacle (MTR "doorWidth",
       0 = clear). The host never lets the leaf open less than this. */
    float blocked() const { return leaf_->blocked; }
    /* Model-space doorway box (pixels), as MTR mapped the part. */
    const float* doorway_min() const { return leaf_->doorway_min; }
    const float* doorway_max() const { return leaf_->doorway_max; }

    /* ---- timing ---- */

    /* MTR's own 0..1 door progress (ramped over open_millis() / close_millis()). */
    double door_value() const { return table_->door_value; }
    /* The vehicle's declared opening / closing durations ("door_animation_time",
       default 3200 ms = MTR's rate). The client door-value ramp and the
       server's departure hold use these same numbers, so drive the motion with
       elapsed_millis() / open_millis() and the visual animation, MTR's own
       door bookkeeping and the train's departure all agree. */
    double open_millis() const { return table_->open_millis; }
    double close_millis() const { return table_->close_millis; }
    /* "closed" / "opening" / "open" / "closing". */
    StrView getState() const {
        switch (table_->door_state) {
            case 1: return make_view(door_state::OPENING, 7);
            case 2: return make_view(door_state::OPEN, 4);
            case 3: return make_view(door_state::CLOSING, 7);
            default: return make_view(door_state::CLOSED, 6);
        }
    }
    DoorState state() const { return static_cast<DoorState>(table_->door_state); }
    /* Milliseconds since the current state began — the clock a custom
       open/close duration should be driven by. */
    double elapsed_millis() const { return table_->elapsed_millis; }
    /* Milliseconds since the previous frame of this vehicle. */
    double frame_delta_millis() const { return table_->frame_delta_millis; }

private:
    const JcmDoorLeafTable* table_;
    const JcmDoorLeaf* leaf_;
};

/* ABI 17: the answer of VehicleScript::door_animation for one leaf.
   x / z are MODEL-SPACE offsets in pixels added to the door part's closed
   position (same semantics as doorXMultiplier / doorZMultiplier); leave
   `set` false to keep the leaf closed / unchanged. */
struct DoorOffset {
    float x = 0.0f;
    float z = 0.0f;
    bool  set = false;
};

/**
 * VehicleContext — mirrors VehicleScriptContext as seen by JS.
 * Draw calls append into the frame recorder; the host replays them
 * per car / per bogie exactly like ScriptRenderManager.invoke().
 */
class VehicleContext {
public:
    VehicleContext(FrameRecorder& frame, const JcmFrameInput& in)
        : frame_(&frame), input_(&in) {
#if MTR_NATIVE_ABI_VERSION >= 17
        /* ABI 17: the door-leaf table rides the vehicle snapshot blob right
           after the header. Only an ABI>=17 host writes it (group-17 blobs
           only); validate the magic so a zeroed fallback snapshot (dispose
           without a live buffer) or an older host simply yields "no leaves". */
        if (in.resource_kind == MTR_RESOURCE_VEHICLE && in.snapshot) {
            const uint8_t* base = static_cast<const uint8_t*>(in.snapshot);
            uint32_t magic = 0;
            std::memcpy(&magic, base + JCM_VEHICLE_DOOR_TABLE_OFFSET, sizeof(magic));
            if (magic == MTR_DOOR_TABLE_MAGIC) {
                door_table_ = reinterpret_cast<const JcmDoorLeafTable*>(base + JCM_VEHICLE_DOOR_TABLE_OFFSET);
                const int32_t count = door_table_->count;
                if (count < 0 || count > 4096 || door_table_->abi_version < 17) door_table_ = nullptr;
            }
        }
#else
        (void) in;
#endif
    }

    /* Model draw style (ABI 16): tint + emissive + translucent bits,
    mirroring the JS wrappers' naturalLight() on steroids. Chain it:
        ctx.draw_car_model(m, 0, mats,
                           mtr::ModelStyle().tint(0x80FF8000)
                                             .emissive()
                                             .translucent());
    The default-constructed style draws exactly like the pre-ABI-16
    path (no tint, opaque, world light). */
    struct ModelStyle {
        int32_t tint_ = 0;            /* 0 = untinted */
        bool emissive_ = false;
        bool translucent_ = false;
        bool natural_light_ = false;

        ModelStyle& tint(uint32_t argb) { tint_ = static_cast<int32_t>(argb); return *this; }
        ModelStyle& emissive() { emissive_ = true; return *this; }
        ModelStyle& translucent() { translucent_ = true; return *this; }
        ModelStyle& natural_light() { natural_light_ = true; return *this; }

        void apply(JcmDrawModel& r) const {
            r.tint = tint_;
            if (emissive_) r.header.flags |= MTR_RECORD_FLAG_EMISSIVE;
            if (translucent_) r.header.flags |= MTR_RECORD_FLAG_TRANSLUCENT;
            if (natural_light_) r.header.flags |= MTR_RECORD_FLAG_NATURAL_LIGHT;
        }
    };

    /* ctx.drawCarModel(model, carIndex, matrices) */
    void draw_car_model(int32_t model_handle, int32_t car, const Matrices* matrices) {
        draw_car_model(model_handle, car, matrices, ModelStyle{});
    }

    void draw_car_model(int32_t model_handle, int32_t car, const Matrices* matrices,
                        const ModelStyle& style) {
        JcmDrawModel& r = frame_->push_model();
        r.model_handle = model_handle;
        r.car = static_cast<uint8_t>(car);
        r.bogie = 0xFF;
        if (matrices) {
            r.pose_offset = matrices->compile();
            r.pose_count = 1;
        }
        style.apply(r);
    }

    /* Bogie variant: ctx.getCarBogieRenderManager(car, bogie).drawModel(...) */
    void draw_bogie_model(int32_t model_handle, int32_t car, int32_t bogie,
                          const Matrices* matrices) {
        draw_bogie_model(model_handle, car, bogie, matrices, ModelStyle{});
    }

    void draw_bogie_model(int32_t model_handle, int32_t car, int32_t bogie,
                          const Matrices* matrices, const ModelStyle& style) {
        JcmDrawModel& r = frame_->push_model();
        r.model_handle = model_handle;
        r.car = static_cast<uint8_t>(car);
        r.bogie = static_cast<uint8_t>(bogie);
        if (matrices) {
            r.pose_offset = matrices->compile();
            r.pose_count = 1;
        }
        style.apply(r);
    }

    /* ctx.playCarSound(sound, car, x, y, z, volume, pitch) */
    void play_car_sound(const char* sound, int32_t car, float x, float y, float z,
                        float volume, float pitch) {
        JcmDrawSound& r = frame_->push_sound(JCM_DRAW_SOUND);
        r.car = static_cast<uint8_t>(car);
        r.x = x; r.y = y; r.z = z;
        r.volume = volume; r.pitch = pitch;
        r.sound_offset = frame_->intern(sound, -1);
        r.sound_len = static_cast<int32_t>(std::strlen(sound));
    }

    /* ctx.playAnnSound(sound, volume, pitch) — only audible when riding */
    void play_ann_sound(const char* sound, float volume, float pitch) {
        JcmDrawSound& r = frame_->push_sound(JCM_DRAW_LOCAL_SOUND);
        r.car = 0;
        r.volume = volume; r.pitch = pitch;
        r.sound_offset = frame_->intern(sound, -1);
        r.sound_len = static_cast<int32_t>(std::strlen(sound));
    }

    /* Access to host services (model handles, host fonts, logging). */
    const JcmHostServices* host() const { return input_->host; }

    /* Full frame input (ABI envelope), needed by GraphicsTexture etc. */
    const JcmFrameInput& input() const { return *input_; }

    FrameRecorder& frame() { return *frame_; }

    /* ---- ABI 17: script-driven door animation ("door_animation_type") ----
       The host lists every door leaf it has seen MTR draw for this vehicle
       (learned over the first frames); the script answers each leaf with
       set_door_offset(), either from render() or — the usual way — by
       overriding VehicleScript::door_animation, which the SDK calls for
       every leaf right before render(). Leaves without an answer stay at
       their closed position; MTR's blocked-doorway floor still applies. */

    int32_t door_leaf_count() const { return door_table_ ? door_table_->count : 0; }

    bool has_door_leaves() const { return door_table_ != nullptr && door_table_->count > 0; }

    /* Leaf by index; throws std::out_of_range like Vehicle::car(). */
    DoorLeaf door_leaf(int32_t i) const {
        if (!door_table_ || i < 0 || i >= door_table_->count) throw std::out_of_range("Vehicle door leaf index");
        const JcmDoorLeaf* leaves = reinterpret_cast<const JcmDoorLeaf*>(door_table_ + 1);
        return DoorLeaf(door_table_, leaves + i);
    }

    /* Emits JCM_DOOR_OFFSET for leaf i: x / z model-space offsets (pixels)
       added to the part's closed position this frame. */
    void set_door_offset(int32_t leaf_index, float x, float z) {
        if (!door_table_ || leaf_index < 0 || leaf_index >= door_table_->count) return;
        JcmDoorOffset& r = frame_->push_door_offset(leaf_index);
        r.x = x;
        r.z = z;
    }

    /* Vehicle door phase (same values for every leaf this frame). */
    DoorState door_state() const { return door_table_ ? static_cast<DoorState>(door_table_->door_state) : DoorState::CLOSED; }
    StrView getDoorState() const {
        switch (door_state()) {
            case DoorState::OPENING: return make_view(door_state::OPENING, 7);
            case DoorState::OPEN: return make_view(door_state::OPEN, 4);
            case DoorState::CLOSING: return make_view(door_state::CLOSING, 7);
            default: return make_view(door_state::CLOSED, 6);
        }
    }
    double door_elapsed_millis() const { return door_table_ ? door_table_->elapsed_millis : 0.0; }

private:
    FrameRecorder* frame_;
    const JcmFrameInput* input_;
    const JcmDoorLeafTable* door_table_ = nullptr;
};

} /* namespace mtr */
