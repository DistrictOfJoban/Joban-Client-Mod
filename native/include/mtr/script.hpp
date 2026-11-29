/**
 * script.hpp — native script registration.
 *
 * Usage (vehicle example):
 *
 *   struct MyVehicleState { mtr::CycleTracker dest{"KOWLOON|TSUEN WAN"}; };
 *
 *   struct MyVehicleScript : mtr::VehicleScript<MyVehicleState> {
 *       static constexpr auto ID = "demo:vehicle";
 *
 *       void create(VehicleContext& ctx, MyVehicleState& state,
 *                   const Vehicle& vehicle) override { ... }
 *       void render(VehicleContext& ctx, MyVehicleState& state,
 *                   const Vehicle& vehicle) override { ... }
 *
 *       // ABI 17: only for scripts named by a vehicle's "door_animation_type"
 *       void door_animation(VehicleContext& ctx, MyVehicleState& state,
 *                           const Vehicle& vehicle, const DoorLeaf& door,
 *                           DoorOffset& out) override {
 *           out.set = true;   // {x, z} model-space offsets, pixels
 *           out.z = door.signed_z_multiplier() * progress;
 *       }
 *   };
 *
 *   MTR_REGISTER_VEHICLE_SCRIPT(MyVehicleScript)
 *
 * This mirrors the JS lifecycle functions create/render/dispose and, for
 * door scripts, getDoorAnimation(ctx, state, vehicle, door).
 * Per-instance `state` blocks are allocated by the HOST (one per
 * vehicle / PIDS / block-entity, exactly like JCM creates one
 * `state` JS object per ScriptInstance) and passed through
 * JcmFrameInput.state / state_size.
 */
#pragma once

#include "mtr_native.h"
#include "frame.hpp"
#include "crash_guard.hpp"
#include "vehicle.hpp"
#include "pids.hpp"
#include "psd.hpp"
#include "eyecandy.hpp"
#include "lift.hpp"
#include "levelcrossing.hpp"
#include "faremachine.hpp"
#include "announcement.hpp"
#include "api.hpp"
#include <cstring>
#include <new>
#include <type_traits>
#include <unordered_set>

namespace mtr {

/* Host-side frame buffers: attached once, reused for the whole module
   lifetime. The host serializes render calls per script module on one
   background thread (mirrors JCM's per-script single-thread executor),
   so plain storage is safe. Double buffering between mtrRender calls
   happens host-side: it reads the previous frame while we fill the
   next one. */
struct HostBuffers {
    static constexpr int32_t MAX_RECORDS  = 256;
    static constexpr int32_t MAX_MATRICES = 128;
    static constexpr int32_t MAX_STRING   = 32 * 1024;
    static constexpr int64_t MAX_PIXEL    = 2048LL * 2048LL * 4;
    static constexpr int32_t MAX_FLOAT    = 1024;

    /* Record slots must fit the LARGEST record struct (JcmDrawText). */
    alignas(64) uint8_t records[sizeof(JcmDrawText) * MAX_RECORDS];
    alignas(64) float  matrix_arena[MAX_MATRICES * 16];
    alignas(64) char   string_arena[MAX_STRING];
    /* 1 MB initial pixel arena (512x512 BGRA8) — grows on demand up to
       MAX_PIXEL (see FrameRecorder::push_pixels) and DECAYS back toward
       this floor after the spike has passed (FrameRecorder's idle shrink),
       keeping the per-module footprint small when scripts paint little or
       nothing. This used to be a flat 16 MB per module, which dominated
       the reported native memory usage. */
    alignas(64) uint8_t pixel_arena[512 * 512 * 4];
    alignas(64) float  float_arena[MAX_FLOAT];
};

namespace detail {

inline FrameRecorder& recorder() {
    static FrameRecorder rec;
    return rec;
}

/* Module-level host buffers. Heap-backed on purpose: a 16 MB static
   aggregate is emitted by Apple ld64 as *initialized* __DATA (comdat
   zero aggregates become file-backed data), which bloated every macOS
   dylib to ~17 MB. `new` gives demand-zero pages on all three platforms
   and keeps the one-time attach semantics.

   A bare re-assignable pointer instead of the old
   `static std::unique_ptr<HostBuffers> buffers(new HostBuffers())`:
   release_module_buffers() (the mtrCleanup entry) hands the block back
   to the allocator when the bridge closes the module, so a KEPT-LOADED
   DSO no longer pins ~1.2 MB of frame buffers per reload generation —
   the old design left the mapping's static destructors un-run forever
   (the DSO is never dlclosed), so every F3+T leaked one block. A later
   install_frame() on the SAME mapping simply allocates a fresh block. */
inline HostBuffers*& host_buffers() {
    static HostBuffers* buffers = nullptr;
    return buffers;
}

inline void install_frame() {
    HostBuffers*& buffers = host_buffers();
    if (buffers == nullptr) {
        buffers = new HostBuffers();
        recorder().attach(buffers->records, buffers->matrix_arena,
                          buffers->string_arena, buffers->pixel_arena,
                          sizeof(buffers->pixel_arena), buffers->float_arena);
    }
    /* Per-frame work is begin_frame() ONLY: attach() would slam the
       recorder back onto the initial inline pixel arena (pixel_owned_ =
       false), orphaning any heap arena push_pixels() grew in a previous
       frame — a per-frame attach therefore LEAKED exactly the growth it
       was meant to reuse. The one-shot attach above runs on first
       allocation and on the first frame after a cleanup re-alloc, which
       is also what keeps the recorder and the buffer block in lock-step
       (release_module_buffers() detaches and nulls together). */
    recorder().begin_frame();
}

/* mtrCleanup body — the OPTIONAL module-level cleanup entry the bridge
   resolves (load_symbol("mtrCleanup")) and calls from its module-close
   path once every instance is disposed and the host confirmed the last
   frame's replay is done. Releases the module-level heap frame buffers
   and detaches the recorder (which also frees a spike-grown heap pixel
   arena). Idempotent; old bridges that never call mtrCleanup keep the
   legacy behaviour (buffers live until process exit), and a module
   re-opened from the kept-loaded mapping re-allocates on its next
   render. Mirrors the JS side's script-instance teardown, not a DSO
   unload: the mapping itself STAYS loaded by design (ABI 10). */
inline void release_module_buffers() {
    HostBuffers*& buffers = host_buffers();
    if (buffers == nullptr) return;   /* idempotent no-op */
    /* detach() BEFORE the delete: once push_pixels() grew past the
       inline arena, the recorder's pixel_arena_ points at a HEAP block
       the recorder owns — delete only frees HostBuffers itself (the
       initial 1 MiB inline arena), while detach() releases the grown
       block (through the deferred reclaimer when attached). */
    recorder().detach();
    delete buffers;
    buffers = nullptr;
}

} /* namespace detail */

/* ------------------------------------------------------------------ */
/* Kind adapters: Context / Wrapper / snapshot construction            */
/* ------------------------------------------------------------------ */

namespace detail {

struct VehicleAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_VEHICLE;
    static constexpr const char* TYPE = "vehicle";
    using Context = VehicleContext;
    using Wrapper = Vehicle;
    using Snapshot = JcmVehicleSnapshot;
    static VehicleContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return VehicleContext(f, in);
    }
    static Vehicle make_wrapper(const void* snap) {
        return Vehicle(static_cast<const JcmVehicleSnapshot*>(static_cast<const void*>(snap)));
    }
};

struct PidsAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_PIDS;
    static constexpr const char* TYPE = "pids";
    using Context = PidsContext;
    using Wrapper = Pids;
    using Snapshot = JcmPidsSnapshot;
    static PidsContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return PidsContext(f, in);
    }
    static Pids make_wrapper(const void* snap) {
        return Pids(static_cast<const JcmPidsSnapshot*>(static_cast<const void*>(snap)));
    }
};

struct LiftAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_LIFT;
    static constexpr const char* TYPE = "lift";
    using Context = LiftContext;
    using Wrapper = Lift;
    using Snapshot = JcmLiftSnapshot;
    static LiftContext make_context(FrameRecorder& f, const JcmFrameInput& in) { return LiftContext(f, in); }
    static Lift make_wrapper(const void* snap) { return Lift(static_cast<const JcmLiftSnapshot*>(snap)); }
};

struct EyecandyAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_EYECANDY;
    static constexpr const char* TYPE = "eyecandy";
    using Context = EyeCandyContext;
    using Wrapper = EyeCandy;
    using Snapshot = JcmEyecandySnapshot;
    static EyeCandyContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return EyeCandyContext(f, in);
    }
    static EyeCandy make_wrapper(const void* snap) {
        return EyeCandy(static_cast<const JcmEyecandySnapshot*>(static_cast<const void*>(snap)));
    }
};

struct PsdAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_PSD;
    static constexpr const char* TYPE = "psd";
    using Context = PsdContext;
    using Wrapper = Psd;
    using Snapshot = JcmPsdSnapshot;
    static PsdContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return PsdContext(f, in);
    }
    static Psd make_wrapper(const void* snap) {
        return Psd(static_cast<const JcmPsdSnapshot*>(static_cast<const void*>(snap)));
    }
};

/* ABI 16: the three block-script kinds (level crossing / fare machine /
   announcement), anchored on FangSu blocks via the block-script
   bindings. Same adapter contract as the five above. */
struct LevelCrossingAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_LEVEL_CROSSING;
    static constexpr const char* TYPE = "level_crossing";
    using Context = LevelCrossingContext;
    using Wrapper = LevelCrossing;
    using Snapshot = JcmLevelCrossingSnapshot;
    static LevelCrossingContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return LevelCrossingContext(f, in);
    }
    static LevelCrossing make_wrapper(const void* snap) {
        return LevelCrossing(static_cast<const JcmLevelCrossingSnapshot*>(snap));
    }
};

struct FareMachineAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_FARE_MACHINE;
    static constexpr const char* TYPE = "fare_machine";
    using Context = FareMachineContext;
    using Wrapper = FareMachine;
    using Snapshot = JcmFareMachineSnapshot;
    static FareMachineContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return FareMachineContext(f, in);
    }
    static FareMachine make_wrapper(const void* snap) {
        return FareMachine(static_cast<const JcmFareMachineSnapshot*>(snap));
    }
};

struct AnnouncementAdapter {
    static constexpr int RESOURCE_ID = MTR_RESOURCE_ANNOUNCEMENT;
    static constexpr const char* TYPE = "announcement";
    using Context = AnnouncementContext;
    using Wrapper = Announcement;
    using Snapshot = JcmAnnouncementSnapshot;
    static AnnouncementContext make_context(FrameRecorder& f, const JcmFrameInput& in) {
        return AnnouncementContext(f, in);
    }
    static Announcement make_wrapper(const void* snap) {
        return Announcement(static_cast<const JcmAnnouncementSnapshot*>(snap));
    }
};

} /* namespace detail */

} /* namespace mtr */

/* ------------------------------------------------------------------ */
/* Script base classes                                                 */
/* ------------------------------------------------------------------ */

namespace mtr {

template <typename State, typename Adapter>
class ScriptBase {
public:
    using StateType = State;
    using Kind = Adapter;

    virtual ~ScriptBase() = default;

    /* JS: function create(ctx, state, wrapper) {} */
    virtual void create(typename Adapter::Context& ctx, State& state,
                        const typename Adapter::Wrapper& wrapper) {
        (void)ctx; (void)state; (void)wrapper;
    }

    /* JS: function render(ctx, state, wrapper) {} */
    virtual void render(typename Adapter::Context& ctx, State& state,
                        const typename Adapter::Wrapper& wrapper) {
        (void)ctx; (void)state; (void)wrapper;
    }

    /* JS: function dispose(ctx, state, wrapper) {} */
    virtual void dispose(typename Adapter::Context& ctx, State& state,
                         const typename Adapter::Wrapper& wrapper) {
        (void)ctx; (void)state; (void)wrapper;
    }
};

/* ABI 17: script-driven door animation. A vehicle whose
   mtr_custom_resources.json entry names this script in "door_animation_type"
   has every door leaf positioned by this hook instead of the part's built-in
   doorAnimationType (STANDARD / CONSTANT / PLUG_* ...), so open/close
   timing, easing or plug-then-slide choreography become script content.

   JS: function getDoorAnimation(ctx, state, vehicle, door) { return {x, z}; }

   Called for EVERY leaf of the vehicle right before render(), each frame.
   door.elapsed_millis() is the clock to drive a custom duration with (it
   restarts whenever door.state() changes); door.open_millis() /
   close_millis() are the durations the pack declared
   ("door_animation_time") — the server holds the train until the doors
   have been closed for close_millis() + 1 s, so keep the animation inside
   them. door.signed_z_multiplier() /
   signed_x_multiplier() carry MTR's sign convention so a plain slide is
   `out.set = true; out.z = door.signed_z_multiplier() * progress;`.
   Leaves left with out.set == false stay at their closed position. */
template <typename State>
class VehicleScript : public ScriptBase<State, detail::VehicleAdapter> {
public:
    virtual void door_animation(VehicleContext& ctx, State& state,
                                const Vehicle& vehicle, const DoorLeaf& door,
                                DoorOffset& out) {
        (void)ctx; (void)state; (void)vehicle; (void)door; (void)out;
    }
};

template <typename State>
class PidsScript : public ScriptBase<State, detail::PidsAdapter> {};

template <typename State>
class LiftScript : public ScriptBase<State, detail::LiftAdapter> {};

template <typename State>
class EyecandyScript : public ScriptBase<State, detail::EyecandyAdapter> {};

/* ABI 12: platform screen door glass / top-panel scripts. */
template <typename State>
class PsdScript : public ScriptBase<State, detail::PsdAdapter> {};

/* ABI 16: the three block-script kinds. */
template <typename State>
class LevelCrossingScript : public ScriptBase<State, detail::LevelCrossingAdapter> {};

template <typename State>
class FareMachineScript : public ScriptBase<State, detail::FareMachineAdapter> {};

template <typename State>
class AnnouncementScript : public ScriptBase<State, detail::AnnouncementAdapter> {};

} /* namespace mtr */

/* ------------------------------------------------------------------ */
/* Registration: expands the module exports                            */
/* ------------------------------------------------------------------ */

#define MTR_INTERNAL_EXPORTS(ScriptType, TypeString, IdString)                  \
    extern "C" {                                                                \
    MTR_NATIVE_EXPORT uint32_t mtrNativeAbiVersion(void) {                      \
        return MTR_NATIVE_ABI_VERSION;                                          \
    }                                                                           \
    MTR_NATIVE_EXPORT const char* mtrScriptType(void) { return TypeString; }    \
    MTR_NATIVE_EXPORT const char* mtrScriptId(void) { return IdString; }        \
    MTR_NATIVE_EXPORT size_t mtrStateSize(void) {                               \
        return sizeof(typename ScriptType::StateType);                          \
    }                                                                           \
    static ::mtr::detail::ScriptBox<ScriptType> mtr_g_script;                   \
    MTR_NATIVE_EXPORT void mtrInit(const JcmFrameInput* in) {                   \
        mtr_g_script.init_state(in);                                            \
    }                                                                           \
    MTR_NATIVE_EXPORT int32_t mtrCreate(const JcmFrameInput* in) {              \
        MTR_GUARDED_BODY(return mtr_g_script.lifecycle<0>(in, nullptr))         \
    }                                                                           \
    MTR_NATIVE_EXPORT int32_t mtrRender(const JcmFrameInput* in,                \
                                        JcmFrameOutput* out) {                  \
        /* A fault inside a script must disable THAT module, not kill the game. \
           See crash_guard.hpp. */                                             \
        MTR_GUARDED_BODY(return mtr_g_script.lifecycle<1>(in, out))             \
    }                                                                           \
    MTR_NATIVE_EXPORT int32_t mtrDispose(const JcmFrameInput* in) {             \
        MTR_GUARDED_BODY(return mtr_g_script.lifecycle<2>(in, nullptr))         \
    }                                                                           \
    /* ABI 11 optional module-level cleanup: the bridge resolves this with      \
       load_symbol (absent = legacy module, never called) and invokes it from  \
       the module-close path AFTER the last instance is disposed and the      \
       host confirmed the last frame's replay is done. Releases the module-   \
       level frame buffers (HostBuffers + any spike-grown pixel arena) so a   \
       kept-loaded DSO does not pin heap memory between reload generations.  \
       Idempotent; a re-opened module re-allocates on its next render. */     \
    MTR_NATIVE_EXPORT void mtrCleanup(void) {                                   \
        ::mtr::detail::release_module_buffers();                                \
    }                                                                           \
    } /* extern "C" */

#define MTR_REGISTER_VEHICLE_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "vehicle", S::ID)
#define MTR_REGISTER_PIDS_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "pids", S::ID)
#define MTR_REGISTER_LIFT_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "lift", S::ID)
#define MTR_REGISTER_EYECANDY_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "eyecandy", S::ID)
#define MTR_REGISTER_PSD_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "psd", S::ID)
/* ABI 16: block-script kinds (FangSu-anchored). */
#define MTR_REGISTER_LEVEL_CROSSING_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "level_crossing", S::ID)
#define MTR_REGISTER_FARE_MACHINE_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "fare_machine", S::ID)
#define MTR_REGISTER_ANNOUNCEMENT_SCRIPT(S) \
    MTR_INTERNAL_EXPORTS(S, "announcement", S::ID)

namespace mtr { namespace detail {

/**
 * ScriptBox — adapts a typed ScriptType onto the C exports.
 *
 * Per-instance state: the host owns the state block (JcmFrameInput.state /
 * state_size, one per instance) but its CONTENTS ARE UNINITIALISED — a
 * zero-filled block is not a valid State unless State is trivially copyable.
 * The host therefore calls mtrInit() once after allocating; that is where the
 * placement-new happens, and it is also the ABI-6 answer to the older
 * "assume zeroed memory is fine" contract, which only ever worked by accident
 * on MSVC (libstdc++'s std::string keeps its buffer pointer inline, so a
 * zeroed one dereferences null).
 *
 * Defensive fallbacks, in case a caller skips mtrInit():
 *   - init_state() is idempotent, so a host that calls it twice is harmless;
 *   - lifecycle() also constructs on first use, so an mtrRender() without a
 *     preceding mtrCreate() cannot read an unconstructed object;
 *   - when the host passes no state at all, a module-local block is used.
 */
template <typename ScriptType>
struct ScriptBox {
    ScriptType script;
    typename ScriptType::StateType* fallback_state = nullptr;
    /* ABI 6 state tracking. The host may own SEVERAL blocks over the module's
       lifetime (one per instance, and one at a time per module because the host
       serialises per instance), and it may hand them over in any order. Identity
       of the block is therefore what decides re-construction — not a plain
       "already initialised" flag, which would silently skip construction for a
       second instance and let the script run on unconstructed memory. */
    std::unordered_set<void*> live_states;
    void* create_records_state = nullptr;

    using State = typename ScriptType::StateType;
    using Adapter = typename ScriptType::Kind;

    /* ABI 6: mtrInit — construct the State inside the host's block.
       Called once per instance, right after the host allocates the block.
       Each live block is constructed once, even when vehicles alternate every
       frame. Switching to another live instance must not destroy or reset the
       previous one. Only mtrDispose removes and destroys that instance. */
    void init_state(const JcmFrameInput* in) {
        if (!in) return;
        State* state = resolve_state(*in);
        if (!state) return;
        void* block = static_cast<void*>(state);

        if (live_states.find(block) != live_states.end()) return;
        if constexpr (!std::is_trivially_default_constructible_v<State>) {
            new (static_cast<void*>(state)) State();
        }
        live_states.insert(block);
    }

    template <int Phase> /* 0=create 1=render 2=dispose */
    int32_t lifecycle(const JcmFrameInput* in, JcmFrameOutput* out) {
        if (!in) return -1;
        if (in->abi_version != MTR_NATIVE_ABI_VERSION) return -2;
        if (in->resource_kind != Adapter::RESOURCE_ID) return -3;

        /* ABI 10: publish the host's deferred-reclamation hook BEFORE the
           frame runs — begin_frame() (inside install_frame) may shrink a
           spike-grown pixel arena, and the replaced block's free belongs
           on the host's reclaimer thread, not this JVM-owned one. Hosts
           predating ABI 10 leave host->defer_free null: the recorder then
           keeps the synchronous free and behaves exactly like ABI 9. */
        recorder().set_defer_hook(in->host);

        if constexpr (Phase == 1) {
            if (create_records_state != in->state || in->state == nullptr) install_frame();
            create_records_state = nullptr;
        } else {
            install_frame();
        }

        /* Resolve the state block for this instance. mtrInit() should already
           have constructed it; do it here too so a create/render that arrives
           first (a driver that skips mtrInit, or an out-of-order first frame)
           still operates on a valid object. */
        State* state = resolve_state(*in);
        init_state(in);

        auto ctx = Adapter::make_context(recorder(), *in);
        auto wrapper = Adapter::make_wrapper(in->snapshot);

        if constexpr (Phase == 0) {
            script.create(ctx, *state, wrapper);
            create_records_state = in->state;
        } else if constexpr (Phase == 1) {
            /* ABI 17: script-driven door animation — one door_animation()
               call per leaf BEFORE render(), so render() still sees the
               frame's leaf answers and may add its own set_door_offset()
               calls. No-op for modules never named by door_animation_type
               (the host then passes no leaf table) and for every other
               script kind (if constexpr drops the branch). */
            if constexpr (Adapter::RESOURCE_ID == MTR_RESOURCE_VEHICLE) {
                const int32_t leafCount = ctx.door_leaf_count();
                for (int32_t i = 0; i < leafCount; i++) {
                    DoorOffset offset;
                    script.door_animation(ctx, *state, wrapper, ctx.door_leaf(i), offset);
                    if (offset.set) ctx.set_door_offset(i, offset.x, offset.z);
                }
            }
            script.render(ctx, *state, wrapper);
            recorder().write_output(*out);
        } else {
            try { script.dispose(ctx, *state, wrapper); }
            catch (...) { destroy_state(state); throw; }
            destroy_state(state);
        }
        return 0;
    }

private:
    void destroy_state(State* state) {
        if (state) state->~State();
        live_states.erase(static_cast<void*>(state));
    }
    State* resolve_state(const JcmFrameInput& in) {
        if (in.state && in.state_size >= sizeof(State)) {
            return static_cast<State*>(in.state);
        }
        if (!fallback_state) {
            static Storage storage;
            fallback_state = storage.addr();
        }
        return fallback_state;
    }

    /* Module-local fallback storage (also used by the benchmark driver). */
    struct Storage {
        alignas(alignof(State)) uint8_t bytes[sizeof(State)];
        State* addr() { return reinterpret_cast<State*>(bytes); }
    };
};

}} /* namespace mtr::detail */
