/**
 * mtr_native.h — Minecraft Transit Railway 4.0 Native Scripting C ABI
 *
 * Mirrors the Joban Client Mod v2.3 (Rhino/JavaScript) scripting surface
 * for vehicle / eye_candy / pids resources, but executes user code as a
 * native shared library — loaded and driven WITHOUT any JNI since layout
 * v2 (the bridge's Panama FFM plane on JDK 22+, or its shared-memory
 * poller plane on any JVM).
 *
 * Design goals (vs. the JS pipeline):
 *   1. ONE host crossing per frame per instance:
 *      the host marshals a POD snapshot in, the script returns a flat
 *      array of draw-call records out. (JS: hundreds of reflective
 *      NativeJavaObject getter calls per frame.)
 *   2. Zero per-frame allocations on the script hot path:
 *      draw calls are bump-allocated inside a double-buffered arena.
 *   3. Identical lifecycle semantics: create -> render -> dispose,
 *      persistent per-instance state, capture-then-replay rendering.
 *
 * ABI stability: everything below is plain C. All structs are versioned
 * via MTR_NATIVE_ABI_VERSION; the host refuses to load modules that
 * report an incompatible version (same behaviour as JCM's script
 * reload-on-mismatch strategy).
 *
 * License: MIT (aligned with Joban Client Mod's LICENSE)
 */
#ifndef MTR_NATIVE_H
#define MTR_NATIVE_H

#include <stdint.h>
#include <stddef.h>

#ifdef _WIN32
#  define MTR_NATIVE_EXPORT __declspec(dllexport)
#else
#  define MTR_NATIVE_EXPORT __attribute__((visibility("default")))
#endif

#ifdef __cplusplus
extern "C" {
#endif

/* ------------------------------------------------------------------ */
/* Version / module identity                                           */
/* ------------------------------------------------------------------ */

/* ABI 11 promotes the vehicle snapshot's _pad0 flags byte (offset 83) to
   door_direction — the JCM door-opening-side extension mirroring
   VehicleWrapper.getDirectionOfDoorOpening(): 0 "not", 1 "left",
   2 "right", 3 "all" (see JcmVehicleSnapshot). The byte was already
   reserved padding in every ABI≤10 layout and no older module reads it, so
   the struct size/offsets and the group-9 blob sharing are unchanged;
   the bump exists so an ABI 11 module is refused by ABI 10 hosts, which
   would otherwise feed it a constant 0 ("not"). ABI 10 modules are
   unaffected and still served (their header declares the same offset as
   _pad0).
   ABI 10 appends JcmHostServices.defer_free: a background reclamation
   hook so scripts can hand DEAD native blocks to the host's off-thread
   reclaimer instead of freeing them synchronously inside mtrRender/mtrDispose
   (which runs on a JVM-owned thread — see the ABI 10 comment on defer_free).
   ABI 10 modules compiled against the new header call a host function slot
   that does not exist in an ABI 9 host (the struct grew), so an old host
   must refuse them — hence the bump. ABI 9 modules are unaffected: the
   bridge still serves their layout and feeds their own ABI number back.
   ABI 9 appends the canonical transport TYPE ids to the vehicle header
   (vehicle_type_offset/len) and to every interchange (type_offset/len),
   exposing the MAGIC MTR Addon's route types alongside the four base modes.
   ABI 9 hosts also stop copying the snapshot per frame and reuse the arena
   views on the host boundary (see bridge.cpp).
   ABI 8 appends invoke_api, Lift snapshots and typed interchange modes.
   ABI 6/7 modules retain their original host prefix and snapshot layouts.
   ABI 7 appends resource-font metrics and baseline text rasterization to
   JcmHostServices. The ABI 6 prefix and snapshot layouts are unchanged.
   ABI 6 — mtrInit(): the host must construct the per-instance state
   object instead of assuming a zeroed block is usable (see mtrStateSize).
   ABI 5 added JcmStop.route_circular_state (per-stop route
   CircularState).  ABI 4 added JcmHostServices.acquire_quad_model
   (host-built textured quad) — bumped because scripts compiled against
   the newer header call a host function slot that does not exist in an
   older host (the struct grew), so an old host must refuse the module
   instead of reading past it.
   ABI 12 adds the PSD (platform screen door) script kind: the new
   MTR_RESOURCE_PSD resource id plus the JcmPsdSnapshot /
   JcmPsdArrival / JcmPsdRoute / JcmPsdDoor snapshot layouts (see the
   structs below). Purely additive — every pre-existing struct, the
   record formats and the host-services table are byte-identical to
   ABI 11 — but the bump keeps the invariant that a module compiled
   against a header a given host predates is refused instead of
   half-driven: an ABI 12 host loads ABI 6–12 modules, an ABI 11 host
   refuses ABI 12 modules (they would only ever see their "psd" script
   type go undriven).
   ABI 13 adds PSD station info: JcmPsdSnapshot._pad0 (offset 124) is
   repurposed as station_offset pointing at the new JcmPsdStation struct
   (with its JcmPsdStationInterchange / JcmPsdStationConnectingGroup
   pools) — the complete station info of the JS psd.stop() wrapper.
   ABI 12 modules remain loadable: the repurposed field was pure padding
   (zeroed by the writer, never read by any module), and every other
   struct, record format and host-services slot is byte-identical to
   ABI 12. An ABI 13 host loads ABI 6–13 modules; an ABI 12 host refuses
   ABI 13 modules (their station-drawing scripts would silently see no
   station data).
   ABI 14 adds the FangSu (方速) 暂缓开通 / RouteStopStatus model to every
   JcmStop: the struct's former _pad0[2] (offsets 82/83) become
   stop_status (0 normal, 1 disabled, 2 skipped) and station_deferred
   (1 = the stop's station is in deferred-opening state). Purely additive —
   the struct size/offsets and every layout group are unchanged, the bytes
   were reserved padding in every ABI≤13 layout and no older module reads
   them, and without the FangSu addon installed both bytes are always 0
   ("normal" / not deferred — identical return values to the
   non-deferred case). The bump keeps the invariant that an ABI 14 host
   loads ABI 6–14 modules while an ABI 13 host refuses ABI 14 modules
   (their stop-status-aware scripts would otherwise silently read padding).
   ABI 15 adds the weather byte to every snapshot kind: JcmVehicleSnapshot
   offset 165 (former _pad1[0]), JcmPidsSnapshot offset 63 (former _pad0),
   JcmLiftSnapshot offset 127 (former _pad0), JcmEyecandySnapshot offset 67
   (former _pad0), and — the only struct with no spare byte — JcmPsdSnapshot
   grows 128 -> 136 with weather at offset 128 (every pool the host writes
   moves with it, all pool offsets are blob-relative and host-computed, so
   ABI 12–14 modules reading only offsets < 128 are unaffected). The value
   mirrors the JS wrappers' getWeather(): 0 "clear", 1 "rain", 2 "thunder",
   straight from the client world. Purely additive — every repurposed byte
   was zeroed padding no older module reads, and the host still writes 0
   whenever the client world is absent. The bump keeps the invariant that
   an ABI 15 host loads ABI 6–15 modules while an ABI 14 host refuses
   ABI 15 modules (their weather-aware scripts would otherwise silently
   read padding).
   ABI 16 extends the frame contract in four directions, all purely
   additive:
   (1) FangSu (方速) service metadata: JcmArrival._pad0 (offset 59)
       becomes a flags byte (bit 0 express service, bit 1 hidden route —
       see MTR_ARRIVAL_FLAG_* below), JcmVehicleSnapshot._pad1[0]
       (offset 166) becomes service_flags with the same two bits, and
       JcmPsdRoute._pad0[0] (offset 13) becomes route flags for the PSD
       route strips. Without FangSu every bit reads 0 — the exact
       non-express / non-hidden answers.
   (2) The NTE-style signal extension: JcmVehicleSnapshot._pad1[1]
       (offset 167) becomes signal_state (0 unknown, 1 clear, 2 caution,
       3 danger), fed by the host's NativeSignalState provider registry —
       signal mods (mtr-nte bridges and friends) push per-vehicle states
       through that public extension point, and without any provider the
       byte stays 0 ("unknown").
   (3) JcmDrawModel grows 24 -> 28 bytes: the new tint field (offset 24,
       ARGB, 0 = untouched) plus the header-flag bits
       MTR_RECORD_FLAG_EMISSIVE / _TRANSLUCENT unlock emissive (full-
       brightness), translucent and tinted model draws. Records emitted
       by ABI<=15 modules stay 24 bytes: hosts and the bridge validate
       kind-3 records against the 24-byte ABI 15 minimum (see
       MTR_MODEL_RECORD_MIN) and only read tint when record_size >= 28,
       so old modules keep rendering byte-for-byte while new modules get
       the richer records.
   (4) Three new script kinds: MTR_RESOURCE_LEVEL_CROSSING (5),
       MTR_RESOURCE_FARE_MACHINE (6) and MTR_RESOURCE_ANNOUNCEMENT (7)
       with their snapshot layouts (JcmLevelCrossingSnapshot /
       JcmFareMachineSnapshot / JcmAnnouncementSnapshot below). The kinds
       anchor on FangSu's level-crossing / ticket-barrier / announcement-
       speaker blocks via the block-script bindings; with FangSu absent
       nothing drives them, exactly like the psd kind before a binding
       exists.
   The bump keeps the standing invariant: an ABI 16 host loads ABI
   6–16 modules, an ABI 15 host refuses ABI 16 modules (their express /
   signal / tint / new-kind scripts would otherwise silently read
   padding or see their kind go undriven).
   ABI 17 adds SCRIPT-DRIVEN DOOR ANIMATION for vehicles
   (mtr_custom_resources.json "door_animation_type", the script-side
   counterpart of the JS getDoorAnimation hook):
   (1) The vehicle snapshot blob of an ABI 17 module carries a
       JcmDoorLeafTable (+ JcmDoorLeaf[count]) at byte offset 192 —
       right after the 192-byte JcmVehicleSnapshot, before every pool
       (JCM_VEHICLE_DOOR_TABLE_OFFSET). Each leaf describes one door
       model part the host has seen MTR draw for the vehicle (its
       doorX/ZMultiplier, flipped flag, doorway box, whether MTR has
       that doorway open and how far it is blocked), and the table
       header carries the vehicle's door phase (state / elapsed /
       frame-delta millis) — the clock a custom open/close duration is
       driven by — plus the declared open/close durations
       (open_millis / close_millis, "door_animation_time"; 3200 = MTR's
       rate), which the client door-value ramp and the server's departure
       hold follow. Every pool offset is blob-relative and host-computed,
       so the layout stays self-consistent; ABI 17 modules get their
       own host-side layout group and never share a blob with older
       modules, whose blobs carry no table at all.
   (2) A new frame record JCM_DOOR_OFFSET (9): JcmDoorOffset { leaf
       index, x, z } — the module's answer for one leaf, in model-space
       pixels, applied by the host to MTR's own door-part rendering the
       same frame. The bridge passes it through untouched (no handle
       patching), the SDK exposes it as VehicleContext::set_door_offset
       and the VehicleScript::door_animation hook.
   Purely additive: JcmVehicleSnapshot, JcmFrameInput, JcmFrameOutput,
   every existing record and every host-services slot are byte-identical
   to ABI 16; modules that never emit kind-9 records behave exactly as
   before. An ABI 17 host loads ABI 6–17 modules; an ABI 16 host refuses
   ABI 17 modules (their doors would otherwise silently stay shut). */
#define MTR_NATIVE_ABI_VERSION 17

/* Resource kinds, identical to JCM script contexts. */
enum MtrResourceKind {
    MTR_RESOURCE_VEHICLE  = 0,
    MTR_RESOURCE_PIDS     = 1,
    MTR_RESOURCE_EYECANDY = 2,
    MTR_RESOURCE_LIFT     = 3,
    /* ABI 12: platform screen door glass / top-panel scripts, driven by
       the JCM "屏蔽门脚本编辑器" (PSD Script Editor) item binding. */
    MTR_RESOURCE_PSD      = 4,
    /* ABI 16: road/rail level crossing scripts — anchored on FangSu's
       level_crossing blocks via the block-script bindings. The snapshot
       carries the crossing geometry summary plus the approaching-train
       pool; the script draws barrier arms, lamps and signage. */
    MTR_RESOURCE_LEVEL_CROSSING = 5,
    /* ABI 16: fare machine scripts (ticket barriers / ticket machines) —
       anchored on FangSu's ticket_barrier / ticket_machine blocks. The
       snapshot carries barrier state, fares, the client player's balance
       and nearby arrivals for congestion / prompt rendering. */
    MTR_RESOURCE_FARE_MACHINE  = 6,
    /* ABI 16: station announcement scripts — anchored on FangSu's
       announcement_speaker blocks. The snapshot carries the speaker's
       route/platform bindings, lead seconds and the arrival pool; the
       script schedules audio through the JCM_DRAW_SOUND /
       JCM_DRAW_LOCAL_SOUND records (the unified audio scheduling API). */
    MTR_RESOURCE_ANNOUNCEMENT  = 7
};

/* ------------------------------------------------------------------ */
/* Geometry (mirrors com.lx862.mtrscripting.core.util.Matrices)        */
/* ------------------------------------------------------------------ */

/* Column-major 4x4, matches MC GraphicsHolder stack order. */
typedef struct JcmMat4 {
    float m[16];
} JcmMat4;

/* A compiled pose: an array of matrices applied in order. */
typedef struct JcmPose {
    int32_t   matrix_count;
    int32_t   matrix_offset;   /* into the frame matrix arena */
} JcmPose;

/* ------------------------------------------------------------------ */
/* Draw call records (mirrors ScriptRenderManager draw calls)          */
/*                                                                     */
/* Text / Texture records mirror PIDSDrawCall + TextWrapper /          */
/* TextureWrapper field-for-field so the host can replay them with     */
/* the exact same rendering code paths used for JS scripts.            */
/* ------------------------------------------------------------------ */

/* TextWrapper overflow modes. */
enum MtrTextOverflow {
    MTR_TEXT_OVERFLOW_NONE     = 0,
    MTR_TEXT_OVERFLOW_STRETCH  = 1,  /* .stretchXY() */
    MTR_TEXT_OVERFLOW_SCALE    = 2,  /* .scaleXY()   */
    MTR_TEXT_OVERFLOW_WRAP     = 3,  /* .wrapText()  */
    MTR_TEXT_OVERFLOW_MARQUEE  = 4   /* .marquee()   */
};

/* TextWrapper alignment. */
enum MtrTextAlign {
    MTR_TEXT_ALIGN_LEFT   = -1,
    MTR_TEXT_ALIGN_CENTER = 0,
    MTR_TEXT_ALIGN_RIGHT  = 1
};

/* Render layers (mirrors org.mtr.mod.render.QueuedRenderLayer). */
enum MtrRenderLayer {
    MTR_LAYER_TEXT   = 0,  /* TEXT        */
    MTR_LAYER_LIGHT  = 1,  /* LIGHT_1..3  */
    MTR_LAYER_EXTERIOR = 2,
    MTR_LAYER_INTERIOR = 3
};

enum MtrDrawKind {
    JCM_DRAW_TEXT           = 1,  /* PIDS / common text            */
    JCM_DRAW_TEXTURE        = 2,  /* PIDS / common textured quad   */
    JCM_DRAW_MODEL          = 3,  /* vehicle car / eyecandy model  */
    JCM_DRAW_SOUND          = 4,  /* positional sound              */
    JCM_DRAW_LOCAL_SOUND    = 5,  /* announcement (riding player)  */
    JCM_DRAW_TEXTURE_UPLOAD = 6,  /* GraphicsTexture blit          */
    JCM_DRAW_OUTLINE_SHAPE  = 7,  /* eyecandy collision/outline    */
    JCM_DRAW_BLOCK_EVENT    = 8,  /* eyecandy onBlockUse handshakes*/
    JCM_DOOR_OFFSET         = 9   /* ABI 17: vehicle door leaf     */
};

/* Per-record flags (JcmRecordHeader.flags). Zero for records emitted by
   modules compiled against older SDKs — FrameRecorder::push_record() zeroes
   the whole record, so old binaries simply report "no flags" and hosts
   predating this definition ignore the byte entirely. Both directions stay
   binary compatible: no struct size or field offset changes. */
#define MTR_RECORD_FLAG_NATURAL_LIGHT 0x01u  /* Text/Texture/Rect: take the
                                                world light value instead of
                                                MAX_RENDER_LIGHT (mirrors the
                                                JS wrappers' naturalLight()).
                                                ABI 16 model records: same
                                                meaning. */
#define MTR_RECORD_FLAG_EMISSIVE 0x02u      /* ABI 16, model records: draw
                                                with the host's full-brightness
                                                light (night headlight glass,
                                                lit signs) — mirrors the
                                                eyecandy fullBrightness flag. */
#define MTR_RECORD_FLAG_TRANSLUCENT 0x04u   /* ABI 16, model records: draw
                                                through the translucent render
                                                pass instead of the opaque one
                                                (window glass, fog effects). */

/* Every frame record starts with this header. Records are laid out
   SEQUENTIALLY (variable size): walk with pos += header.record_size.
   This keeps the arena compact regardless of per-kind struct size. */
typedef struct JcmRecordHeader {
    uint8_t  kind;            /* MtrDrawKind */
    uint8_t  flags;           /* MTR_RECORD_FLAG_* */
    uint8_t  _pad0[2];
    int32_t  record_size;     /* total bytes, header included */
} JcmRecordHeader;

typedef struct JcmDrawText {
    JcmRecordHeader header;     /* JCM_DRAW_TEXT */
    uint8_t  shadow;
    uint8_t  bold;
    uint8_t  italic;
    uint8_t  _pad1;
    int32_t  layer;
    int32_t  color;           /* ARGB */
    int32_t  align;           /* MtrTextAlign */
    int32_t  overflow;        /* MtrTextOverflow */
    int32_t  z_order;         /* -1 = auto z-ordering (PIDSScriptContext) */
    double   x, y, w, h;      /* screen-space (PIDS) */
    double   scale;
    double   marquee_duration;  /* -1 = default */
    double   marquee_progress;  /* -1 = time-based */
    int32_t  font_id_offset;  /* into frame string arena, len 0 = MC font */
    int32_t  font_id_len;
    int32_t  text_offset;     /* into frame string arena (UTF-8) */
    int32_t  text_len;
} JcmDrawText;

typedef struct JcmDrawTexture {
    JcmRecordHeader header;     /* JCM_DRAW_TEXTURE */
    int32_t  layer;
    int32_t  color;           /* tint, ARGB */
    double   x, y, w, h;
    float    u1, v1, u2, v2;
    int32_t  z_order;
    int32_t  texture_offset;  /* into frame string arena, e.g. "example:textures/screen.png" */
    int32_t  texture_len;
} JcmDrawTexture;

/* Model draw: vehicle car body / bogie or eyecandy model.
   Mirrors VehicleScriptContext.drawCarModel / EyeCandyScriptContext.drawModel.
   ABI 16 grows the record 24 -> 28 bytes with the trailing tint field; see
   the ABI 16 note above — hosts accept BOTH sizes (24 from ABI<=15 modules,
   28 from ABI 16 ones) because the record stream is walked by
   header.record_size. */
#define MTR_MODEL_RECORD_MIN 24            /* ABI 15 sizeof(JcmDrawModel):
                                              the minimum a host accepts for
                                              a kind-3 record; older modules
                                              emit exactly this. */
typedef struct JcmDrawModel {
    JcmRecordHeader header;     /* JCM_DRAW_MODEL */
    uint8_t  car;             /* vehicle car index (eyecandy: 0) */
    uint8_t  bogie;           /* 0xFF = body, else bogie index */
    uint8_t  _pad1;
    int32_t  model_handle;    /* host-side ModelJS handle (see host acquire_model) */
    int32_t  pose_offset;     /* matrix index into frame matrix arena, -1 = identity */
    int32_t  pose_count;
    /* v16 (ABI 16): ARGB tint — 0 (the record default) means "untinted";
       any other value multiplies the model's vertex colour, with the alpha
       byte usable together with MTR_RECORD_FLAG_TRANSLUCENT for faded glass
       (alpha < 255 only shows on the translucent pass). Read only when
       record_size >= 28. */
    int32_t  tint;
} JcmDrawModel;

typedef struct JcmDrawSound {
    JcmRecordHeader header;     /* JCM_DRAW_SOUND or JCM_DRAW_LOCAL_SOUND */
    uint8_t  car;
    uint8_t  _pad1[3];
    float    x, y, z;         /* local offset from car/be origin */
    float    volume;
    float    pitch;
    int32_t  sound_offset;    /* into frame string arena */
    int32_t  sound_len;
} JcmDrawSound;

/* GraphicsTexture upload: BGRA8 pixels, row-major. */
typedef struct JcmDrawTextureUpload {
    JcmRecordHeader header;     /* JCM_DRAW_TEXTURE_UPLOAD */
    int32_t  texture_handle;  /* host GraphicsTexture handle (-1: no host texture) */
    int32_t  width;
    int32_t  height;
    int32_t  dirty_x, dirty_y, dirty_w, dirty_h;  /* dirty rect */
    int64_t  pixel_data_offset; /* into frame pixel arena (BGRA8) */
    int64_t  pixel_data_len;   /* dirty_w * dirty_h * 4 */
} JcmDrawTextureUpload;

typedef struct JcmDrawShape {
    JcmRecordHeader header;     /* JCM_DRAW_OUTLINE_SHAPE */
    uint8_t  is_collision;    /* 1 = collision (max 1.5 blocks), 0 = outline */
    uint8_t  _pad1[3];
    int32_t  box_count;       /* VoxelShapeWrapper boxes, AABB triples */
    int32_t  box_offset;      /* byte offset into frame float arena: 6 floats per box */
} JcmDrawShape;

/* ABI 17: one door leaf's animation answer (vehicle scripts). Emitted from
   mtrRender for a vehicle whose mtr_custom_resources.json entry names this
   script in "door_animation_type"; leaf_index addresses the
   JcmDoorLeafTable the host passed in the snapshot (see
   JCM_VEHICLE_DOOR_TABLE_OFFSET). x / z are MODEL-SPACE offsets in pixels,
   added to the door part's closed position exactly like MTR's own
   doorXMultiplier / doorZMultiplier curves — 0 / 0 means "closed". The host
   applies MTR's blocked-doorway floor on top and ignores indices outside
   the table. 20 bytes (padded to 24 by the SDK's 8-aligned record slots;
   hosts step by header.record_size as for every record). */
typedef struct JcmDoorOffset {
    JcmRecordHeader header;     /* JCM_DOOR_OFFSET */
    int32_t  leaf_index;      /* index into JcmDoorLeafTable.leaves */
    float    x;               /* model-space X offset (pixels) */
    float    z;               /* model-space Z offset (pixels) */
} JcmDoorOffset;

/* ------------------------------------------------------------------ */
/* Data snapshots (marshalled once per frame, direct ByteBuffer)       */
/*                                                                     */
/* OFFSET CONVENTION (ABI-critical): every *_offset field inside the   */
/* sub-structs below is a byte offset relative to the START of the     */
/* snapshot blob — i.e. relative to the pointer passed as              */
/* JcmFrameInput.snapshot. string_pool_offset/len describe where the  */
/* shared UTF-8 string pool lives inside the blob (bookkeeping + host  */
/* marshalling).                                                       */
/* ------------------------------------------------------------------ */

/* Mirrors VehicleWrapper.Stop. */
typedef struct JcmStop {
    int64_t  route_id;
    int64_t  station_id;
    int64_t  platform_id;
    double   distance;          /* rail progress, -1 if unavailable */
    double   dwell_time_millis;
    int32_t  name_offset;       /* UTF-8, into snapshot string pool */
    int32_t  name_len;
    int32_t  destination_offset;
    int32_t  destination_len;
    int32_t  custom_destination_offset;  /* -1 = null */
    int32_t  custom_destination_len;
    int32_t  interchange_count;
    int32_t  interchange_offset; /* into snapshot JcmInterchange pool */
    /* v3 (ABI 3): station exits (JS: station.getExits()). exit_offset
       points at a JcmExit[] pool inside the snapshot blob; 0 = none. */
    int32_t  exit_count;
    int32_t  exit_offset;
    /* v5 (ABI 5): this stop's ROUTE CircularState
       (JS: stop.route.getCircularState(), 0 NONE / 1 CLOCKWISE /
       2 ANTICLOCKWISE). Per-stop data distinguishes route changes when
       a vehicle continues onto a different route. */
    uint8_t  route_circular_state;
    uint8_t  is_route_switchover;
    /* v14 (ABI 14): FangSu's RouteStopStatus for this stop — 0 NORMAL
       (train stops), 1 DISABLED (station 暂缓开通/deferred opening, or the
       platform is crossed out — trains pass through), 2 SKIPPED (train
       takes the station's passing/越行 track). Without the FangSu addon
       the host always writes 0; see FangSuStopStatus.java for the
       soft-dependency probe. Mirrors the mtr::StopStatus enum and the
       mtr::stop_status string ids in vehicle.hpp. */
    uint8_t  stop_status;
    /* v14 (ABI 14): 1 when this stop's station carries FangSu's 暂缓开通
       (deferred opening) flag — the station-level cause behind
       stop_status == DISABLED. Always 0 without FangSu. */
    uint8_t  station_deferred;
} JcmStop;

typedef struct JcmInterchange {
    int32_t color;
    int32_t route_name_offset;
    int32_t route_name_len;
    int32_t transport_mode; /* ABI 8: -1 when older server data omits it */
    /* ABI 9: canonical transport TYPE id into the snapshot string pool —
       "train", "boat", "cable_car", "airplane", or a MAGIC MTR Addon
       extension such as "train_metro" / "train_high_speed". Empty when
       the host cannot resolve a type. */
    int32_t type_offset;
    int32_t type_len;
} JcmInterchange;

/* v3 (ABI 3): station exit, mirrors StationExit (JS: station.getExits()
 * -> Exit.getName() / getDestinations()). name is e.g. "A";
 * destinations are the landmark strings shown under the exit letter. */
typedef struct JcmExit {
    int32_t name_offset;         /* UTF-8, into snapshot string pool */
    int32_t name_len;
    int32_t destination_count;   /* JcmStrRef[] at destination_offset */
    int32_t destination_offset;  /* into snapshot blob (str-ref pool) */
} JcmExit;

/* v3: string reference pair used for exit destination lists. */
typedef struct JcmStrRef {
    int32_t offset;
    int32_t len;
} JcmStrRef;

/* ABI 16: arrival flag bits (JcmArrival.flags / JcmPsdRoute.route_flags
   / JcmVehicleSnapshot.service_flags). Without the FangSu addon every bit
   is 0 — the exact non-express, non-hidden answers, matching the
   pre-FangSu behaviour byte for byte. */
#define MTR_ARRIVAL_FLAG_EXPRESS     0x01u  /* the arrival runs a FangSu
                                               ServiceStop express service —
                                               it overtakes / passes
                                               non-express stations */
#define MTR_ARRIVAL_FLAG_HIDDEN_ROUTE 0x02u /* the arrival's route only
                                               exists in FangSu's hidden-route
                                               client cache (Route.getHidden) */

/* Mirrors ArrivalWrapper. */
typedef struct JcmArrival {
    int64_t  arrival_epoch_millis;   /* already server-offset corrected */
    int64_t  departure_epoch_millis;
    int64_t  deviation_millis;
    int64_t  departure_index;
    int64_t  route_id;
    int64_t  platform_id;
    int32_t  route_color;
    int32_t  car_count;
    uint8_t  realtime;
    uint8_t  is_terminating;
    uint8_t  circular_state;       /* 0 none, 1 clockwise, 2 anticlockwise */
    /* v16 (ABI 16): FangSu service flags — see MTR_ARRIVAL_FLAG_*. Pure
       padding (_pad0) in every ABI<=15 layout, never read by older
       modules, so the struct size/offsets are unchanged. */
    uint8_t  flags;
    int32_t  route_number_offset;  /* UTF-8 strings into snapshot pool */
    int32_t  route_number_len;
    int32_t  route_name_offset;
    int32_t  route_name_len;
    int32_t  destination_offset;
    int32_t  destination_len;
    int32_t  platform_name_offset;
    int32_t  platform_name_len;
} JcmArrival;

/* Mirrors VehicleWrapper.getDirectionOfDoorOpening() — which side(s) of
   the vehicle the doors can open on, relative to the vehicle HEAD (bogie-1
   end), unaffected by travel direction or reversing. See
   JcmVehicleSnapshot.door_direction. */
enum MtrDoorDirection {
    MTR_DOOR_DIRECTION_NOT   = 0,
    MTR_DOOR_DIRECTION_LEFT  = 1,
    MTR_DOOR_DIRECTION_RIGHT = 2,
    MTR_DOOR_DIRECTION_ALL   = 3
};

/* Mirrors VehicleWrapper + NTETrainWrapper flattened. */
typedef struct JcmVehicleSnapshot {
    int64_t  vehicle_id;
    int64_t  siding_id;
    int64_t  this_route_id;
    int64_t  departure_index;
    int32_t  car_count;
    int32_t  transport_mode;      /* 0 TRAIN .. see MtrTransportMode */
    double   speed_kmh;
    double   speed_ms;
    double   rail_progress;
    double   door_value;          /* 0..1 */
    int32_t  notch_level;         /* 0..5 */
    uint8_t  reversed;
    uint8_t  on_route;
    uint8_t  door_opening;
    uint8_t  currently_manual;
    uint8_t  manual_allowed;
    uint8_t  client_player_riding;
    uint8_t  any_car_rendered;
    /* v11 (was _pad0): which side(s) the vehicle's doors can open on —
       mirrors VehicleWrapper.getDirectionOfDoorOpening() (JS:
       vehicle.getDirectionOfDoorOpening()). While dwelling at a platform
       this is reported identically regardless of the current door phase;
       while running it predicts the NEXT stop. Left/right are relative to
       the vehicle head (bogie-1 end), unaffected by reversing. Values: 0
       "not", 1 "left", 2 "right", 3 "all" — see MtrDoorDirection and
       mtr::door_direction. Purely informational: MTR still owns which
       doors actually open. */
    uint8_t  door_direction;
    double   total_dwell_time_millis;
    double   elapsed_dwell_time_millis;
    int64_t  game_time_millis;    /* host wall clock (System.currentTimeMillis) */
    int64_t  in_game_time;        /* 0..24000 ticks */
    /* per-car arrays (length = car_count), offsets into snapshot pools */
    int32_t  car_offset;          /* JcmCar[] */
    int32_t  stop_count;          /* allStops */
    int32_t  stop_offset;
    int32_t  this_route_stop_count;
    int32_t  this_route_stop_offset;
    int32_t  next_route_stop_count;
    int32_t  next_route_stop_offset;
    int32_t  next_stop_index;     /* precomputed for this-route stops */
    /* v2 (ABI 2): current-route identity, mirrors what JS reads from
       thisRouteStops.get(0).route (name / color / CircularState).
       The host marshals these values once per frame. */
    int32_t  route_name_offset;   /* UTF-8 into string pool, "" = unknown */
    int32_t  route_name_len;
    int32_t  route_color;         /* ARGB, host-safe default 0xFF009BC0 */
    uint8_t  circular_state;      /* 0 none, 1 clockwise, 2 anticlockwise */
    /* v15 (ABI 15): the client world's weather state — 0 clear, 1 rain,
       2 thunder — mirroring VehicleWrapper.getWeather(). The host writes
       0 whenever no client world is loaded. Former _pad1[0]; pure padding
       in every ABI<=14 layout, never read by older modules, so the layout
       and the group-9 blob sharing are unchanged. */
    uint8_t  weather;
    /* v16 (ABI 16): FangSu service flags — bit 0 MTR_ARRIVAL_FLAG_EXPRESS
       (this vehicle's next stop is a ServiceStop express service), bit 1
       MTR_ARRIVAL_FLAG_HIDDEN_ROUTE (the current route only exists in
       FangSu's hidden-route cache). Former _pad1[1]; pure padding in every
       ABI<=15 layout. Without FangSu the byte is 0. */
    uint8_t  service_flags;
    /* v16 (ABI 16): the signal state ahead of the vehicle, pushed through
       the host's NativeSignalState registry by signal mods (mtr-nte
       bridges etc.): 0 unknown (no provider / not probed), 1 clear
       (proceed), 2 caution, 3 danger (stop). Former _pad1[2]; pure padding
       in every ABI<=15 layout — see mtr::signal_state. */
    uint8_t  signal_state;
    /* v2: siding display name (JS: vehicle.getSiding().getName()) —
       can contain a user-defined name or description. The two promoted
       v15/v16 bytes exactly consumed the former _pad1[3] (165..167), so
       siding_name_offset keeps its ABI<=14 offset 168 and the struct its
       192 bytes (pinned by native_sdk_test / native_abi_layout). */
    int32_t  siding_name_offset;
    int32_t  siding_name_len;
    int32_t  string_pool_offset;  /* shared string pool */
    int32_t  string_pool_len;
    /* v9 (ABI 9): the vehicle's canonical transport TYPE id into the string
       pool — the base mode ("train", "boat", "cable_car", "airplane") or a
       MAGIC MTR Addon route type ("train_metro", ...). Mirrors
       VehicleWrapper.getTransportType(); scripts read it through
       mtr::Vehicle::getTransportType() (legacy alias: mtr::Train).
       Empty when unresolved. */
    int32_t  vehicle_type_offset;
    int32_t  vehicle_type_len;
} JcmVehicleSnapshot;

typedef struct JcmCar {
    float    length;
    float    width;
    uint8_t  left_door_open;
    uint8_t  right_door_open;
    uint8_t  rendered;            /* ray-traced visibility */
    uint8_t  _pad0;
    int32_t  vehicle_type_offset; /* e.g. "mtr_custom_train_kcx_cab_1" */
    int32_t  vehicle_type_len;
} JcmCar;

/* ------------------------------------------------------------------ */
/* ABI 17: script-driven door animation (vehicle scripts)              */
/*                                                                     */
/* "door_animation_type" in a vehicle's mtr_custom_resources.json entry */
/* names a vehicle script; that script then owns the open/close curve   */
/* of every door leaf of the vehicle instead of the part's built-in     */
/* doorAnimationType (STANDARD / CONSTANT / PLUG_* ...). JS answers    */
/* synchronously through getDoorAnimation(); a native module receives   */
/* the leaves in its snapshot and answers with JCM_DOOR_OFFSET records. */
/*                                                                     */
/* OFFSET CONVENTION: for ABI>=17 layouts the host writes this table   */
/* at byte offset 192 of the vehicle snapshot blob — immediately after */
/* the 192-byte JcmVehicleSnapshot and before every pool (all pool      */
/* offsets are blob-relative and host-computed, so they simply move).  */
/* Blobs written for ABI<=16 modules carry no table; an ABI 17 module  */
/* only ever receives group-17 blobs. Validate magic before reading.    */
/* ------------------------------------------------------------------ */

#define JCM_VEHICLE_DOOR_TABLE_OFFSET 192   /* == sizeof(JcmVehicleSnapshot) */
#define MTR_DOOR_TABLE_MAGIC        0x4A444F52u /* 'J','D','O','R' */

/* JcmDoorLeafTable.door_state — the vehicle's door phase, the clock a
   custom-duration animation is driven by. Same codes as the JS DoorLeaf
   stateCode and the mtr::DoorState enum. */
enum MtrDoorState {
    MTR_DOOR_CLOSED  = 0,   /* fully closed (or never opened)            */
    MTR_DOOR_OPENING = 1,   /* doors commanded open, ramp in progress     */
    MTR_DOOR_OPEN    = 2,   /* fully open / dwelling (or held mid-way)    */
    MTR_DOOR_CLOSING = 3    /* doors commanded closed, ramp in progress   */
};

/* One door leaf the host has seen MTR draw for this vehicle. A leaf is a
   door model part as drawn for one position definition: the part's
   doorXMultiplier / doorZMultiplier, whether the definition is flipped
   and the doorway box MTR mapped the part to (model space, pixels). The
   same leaf recurs for every car of the vehicle. 40 bytes. */
typedef struct JcmDoorLeaf {
    float    x_multiplier;    /* part doorXMultiplier (raw)                  */
    float    z_multiplier;    /* part doorZMultiplier (raw)                  */
    float    blocked;         /* doorway blocked amount (MTR "doorWidth"), 0 = clear */
    uint8_t  flipped;         /* position definition flipped (part drawn rotated 180) */
    uint8_t  open;            /* 1 = MTR has this doorway in its open set    */
    uint8_t  _pad0[2];
    float    doorway_min[3];  /* model-space doorway box, pixels             */
    float    doorway_max[3];
} JcmDoorLeaf;

/* Table header at JCM_VEHICLE_DOOR_TABLE_OFFSET; leaves[] follows at +64. */
typedef struct JcmDoorLeafTable {
    uint32_t magic;           /* MTR_DOOR_TABLE_MAGIC                        */
    uint32_t abi_version;     /* 17                                           */
    int32_t  count;           /* JcmDoorLeaf entries that follow              */
    int32_t  capacity;        /* == count (reserved)                          */
    int32_t  door_state;      /* MtrDoorState                                 */
    int32_t  _pad0;
    double   door_value;      /* MTR's own 0..1 progress (== snapshot.door_value) */
    double   elapsed_millis;  /* ms since door_state began                    */
    double   frame_delta_millis; /* ms since the previous frame of this vehicle */
    double   open_millis;     /* declared opening duration ("door_animation_time", 3200 = MTR) */
    double   close_millis;    /* declared closing duration; the train departs close_millis + 1000 after the close command */
    /* JcmDoorLeaf leaves[count]; immediately after this struct */
} JcmDoorLeafTable;

#ifdef __cplusplus
static_assert(sizeof(JcmDoorOffset)     == 20, "JcmDoorOffset layout changed");
static_assert(sizeof(JcmDoorLeaf)      == 40, "JcmDoorLeaf layout changed");
static_assert(sizeof(JcmDoorLeafTable) == 64, "JcmDoorLeafTable layout changed");
static_assert(JCM_VEHICLE_DOOR_TABLE_OFFSET == 192, "door table must follow JcmVehicleSnapshot");
#endif

/* Mirrors PIDSWrapper. */
typedef struct JcmPidsSnapshot {
    int64_t  block_pos[3];
    int64_t  station_id;
    int64_t  game_time_millis;
    int64_t  in_game_time;
    int32_t  width;               /* display width  (1.0 unit = 16 px) */
    int32_t  height;
    int32_t  rows;
    int8_t   pids_type;           /* 0 single, 1 double-sided ... */
    uint8_t  key_block;
    uint8_t  platform_number_hidden;
    /* v15 (ABI 15): the client world's weather state — 0 clear, 1 rain,
       2 thunder — mirroring PIDSWrapper.getWeather(); 0 without a world.
       Former _pad0; pure padding in every ABI<=14 layout. */
    uint8_t  weather;
    int32_t  arrival_count;
    int32_t  arrival_offset;      /* JcmArrival[] */
    int32_t  row_hidden_bits;     /* bit i = row i hidden (mirrors isRowHidden) */
    int32_t  custom_message_count;
    int32_t  custom_message_offset; /* JcmStrRef[] */
    int32_t  target_platform_count;
    int32_t  target_platform_offset; /* int64[] */
    int32_t  string_pool_offset;
    int32_t  string_pool_len;
} JcmPidsSnapshot;

/* ------------------------------------------------------------------ */
/* ABI 12: PSD (platform screen door) snapshots                        */
/*                                                                     */
/* Drives the psdScripts entries of mtr_custom_resources.json — the    */
/* same offset convention as every other snapshot: all *_offset        */
/* fields are byte offsets relative to the START of the snapshot blob  */
/* (the pointer passed as JcmFrameInput.snapshot).                     */
/* ------------------------------------------------------------------ */

/* One arrival at the PSD's platform, mirroring the JS PSD arrival
   wrapper: everything JcmArrival carries, plus the door units of this
   wall run that will open for the train. door_offset points at an
   int32[] of 1-based unit numbers (see JcmPsdDoor.number). */
typedef struct JcmPsdArrival {
    JcmArrival arrival;         /* 96 bytes, identical to the PIDS pool */
    int32_t  door_count;        /* number of door units that will open */
    int32_t  door_offset;       /* int32[] into the snapshot blob */
} JcmPsdArrival;

/* One route calling at the PSD's platform: identity plus its stop
   list. Stops reuse the vehicle JcmStop layout (name, destination,
   custom destination, interchanges, exits, circular state), so a PSD
   script can draw a full interchange-rich route strip. dataFetchMode
   SKIP marshals route identity with stop_count == 0. */
typedef struct JcmPsdRoute {
    int64_t  route_id;
    int32_t  route_color;         /* ARGB */
    uint8_t  circular_state;      /* 0 none, 1 clockwise, 2 anticlockwise */
    /* v16 (ABI 16): FangSu service flags for this route's stop at the
       PSD's platform — bit 0 MTR_ARRIVAL_FLAG_EXPRESS (the route runs an
       express ServiceStop here, so its stops carry SKIPPED statuses),
       bit 1 MTR_ARRIVAL_FLAG_HIDDEN_ROUTE. Former _pad0[0]; pure padding
       in every ABI<=15 layout. */
    uint8_t  route_flags;
    uint8_t  _pad0[2];
    int32_t  name_offset;         /* UTF-8 into string pool */
    int32_t  name_len;
    int32_t  number_offset;       /* route number, may be empty */
    int32_t  number_len;
    int32_t  type_offset;         /* canonical transport type id ("train",
                                     "train_metro", ...) into string pool */
    int32_t  type_len;
    int32_t  stop_count;          /* JcmStop[] at stop_offset */
    int32_t  stop_offset;
} JcmPsdRoute;

/* One door unit of the bound PSD wall run. A unit is the sliding panel
   group of adjacent psd_door blocks (a LEFT+RIGHT pair, or
   LEFT+CENTER+RIGHT for the 3-block style); pos is the lower-half
   block of the unit's first door block, number is the 1-based index
   counted from the start of the wall run in facing.rotateYClockwise()
   direction. */
typedef struct JcmPsdDoor {
    int64_t  pos[3];
    int32_t  number;              /* 1-based along the wall */
    uint8_t  open;                /* current state: any panel door value > 0 */
    uint8_t  locked;              /* 1 = door locked (UNLOCKED property off) */
    uint8_t  _pad0[2];
} JcmPsdDoor;

/* Mirrors the JS PSDWrapper (com.lx862.jcm.mod.scripting.psd.PSDWrapper):
   the bound glass or top block, its platform, the door units of its wall
   run, arrivals with door-open predictions, and the routes calling at
   the platform. */
typedef struct JcmPsdSnapshot {
    int64_t  block_pos[3];        /* the bound block (glass: lower half) */
    int64_t  platform_id;         /* 0 = no platform within range */
    int64_t  station_id;          /* 0 = none */
    int64_t  game_time_millis;    /* host wall clock, offset-corrected */
    int64_t  in_game_time;        /* 0..24000 ticks */
    double   door_value;          /* current 0..1, max over the wall doors */
    int32_t  psd_type;            /* 0 = glass, 1 = top */
    int32_t  width;               /* canvas in PIDS pixels (1.0 = 16 px) */
    int32_t  height;
    int32_t  door_count;          /* JcmPsdDoor[] */
    int32_t  door_offset;
    int32_t  arrival_count;       /* JcmPsdArrival[] */
    int32_t  arrival_offset;
    int32_t  route_count;         /* JcmPsdRoute[] */
    int32_t  route_offset;
    int32_t  platform_number_offset; /* UTF-8 into string pool, "" = none */
    int32_t  platform_number_len;
    /* v13 (ABI 13): the STATION's name. The writer has always stored the
       station name here (platform.getStationName()); the field was
       mislabeled "platform_name" in ABI 12. Pure source rename — the
       wire offset/len (108/112) are unchanged. */
    int32_t  station_name_offset;
    int32_t  station_name_len;
    int32_t  string_pool_offset;
    int32_t  string_pool_len;
    /* v13 (ABI 13): blob-relative offset of the JcmPsdStation struct —
       the complete station info of the JS psd.stop() wrapper (identity,
       fare zones, interchange routes, connecting stations, exits,
       platform numbers). -1 = no station. Was pure _pad0 padding in
       ABI 12 (zeroed by the writer, never read by any module), so the
       snapshot layout is unchanged and ABI 12 modules keep loading. */
    int32_t  station_offset;
    /* v15 (ABI 15): the client world's weather state — 0 clear, 1 rain,
       2 thunder — mirroring PSDWrapper.getWeather(); 0 without a world.
       JcmPsdSnapshot had no spare byte, so the struct grows 128 -> 136:
       every pool the host writes moves with it, but all pool offsets are
       blob-relative and host-computed, so ABI 12-14 modules (which read
       only offsets < 128) are unaffected. */
    uint8_t  weather;
    uint8_t  _pad0[7];
} JcmPsdSnapshot;

#ifdef __cplusplus
/* Layout guards: the Java writer (NativeContentSnapshot.psd) hard-codes
   these offsets/sizes — a struct edit without a matching Java edit is a
   silent data-corruption bug, so pin them here at compile time. */
static_assert(sizeof(JcmPsdArrival) == 104, "JcmPsdArrival layout changed");
static_assert(sizeof(JcmPsdRoute)   == 48,  "JcmPsdRoute layout changed");
static_assert(sizeof(JcmPsdDoor)    == 32,  "JcmPsdDoor layout changed");
static_assert(sizeof(JcmPsdSnapshot) == 136, "JcmPsdSnapshot layout changed");
#endif

/* ABI 13: the station a PSD belongs to — mirrors the JS psd.stop()
 * wrapper (PSDWrapper.PSDStationWrapper). Same offset convention as the
 * rest of the PSD snapshot: every *_offset is relative to the start of
 * the snapshot blob. The interchange / connecting-group entries reuse
 * the JcmInterchange semantics (color + transport mode + canonical
 * transport type id) but carry their own layout so the route id fits.
 */

/* One route calling at the station (or at one of its walkable connecting
   stations, when referenced from a JcmPsdStationConnectingGroup). */
typedef struct JcmPsdStationInterchange {
    int64_t  route_id;             /* +0  */
    int32_t  color;                /* +8  ARGB */
    int32_t  transport_mode;       /* +12 -1 = unknown */
    int32_t  name_offset;          /* +16 UTF-8 into string pool */
    int32_t  name_len;             /* +20 */
    int32_t  type_offset;          /* +24 canonical transport type id */
    int32_t  type_len;             /* +28 */
} JcmPsdStationInterchange;        /* 32 bytes */

/* The routes of one walkable connecting (interchange) station, grouped
   under that station's name — mirrors psd.stop().connectingInterchanges()
   (JS: a Map keyed by the connecting station name). */
typedef struct JcmPsdStationConnectingGroup {
    int32_t  station_name_offset;  /* +0 connecting station name */
    int32_t  station_name_len;     /* +4 */
    int32_t  route_count;          /* +8 */
    int32_t  route_offset;         /* +12 -> JcmPsdStationInterchange[] */
} JcmPsdStationConnectingGroup;    /* 16 bytes */

/* The complete station info. Exits reuse the vehicle JcmExit layout
   (name + JcmStrRef[] destinations); connected stations and platform
   numbers are plain JcmStrRef[] pools. */
typedef struct JcmPsdStation {
    int64_t  station_id;               /* +0 */
    int32_t  color;                    /* +8  ARGB, 0 = unset */
    int32_t  _pad0;                    /* +12 */
    int64_t  zone1;                    /* +16 0 = unset */
    int64_t  zone2;                    /* +24 */
    int64_t  zone3;                    /* +32 */
    int32_t  name_offset;              /* +40 UTF-8 into string pool */
    int32_t  name_len;                 /* +44 */
    int32_t  color_hex_offset;         /* +48 "#RRGGBB" into string pool, "" = unset */
    int32_t  color_hex_len;            /* +52 */
    int32_t  interchange_count;        /* +56 routes at this station */
    int32_t  interchange_offset;       /* +60 -> JcmPsdStationInterchange[] */
    int32_t  connecting_count;         /* +64 walkable connecting stations */
    int32_t  connecting_offset;        /* +68 -> JcmPsdStationConnectingGroup[] */
    int32_t  connected_station_count;  /* +72 */
    int32_t  connected_station_offset; /* +76 -> JcmStrRef[] */
    int32_t  exit_count;               /* +80 */
    int32_t  exit_offset;              /* +84 -> JcmExit[] */
    int32_t  platform_count;           /* +88 platform numbers */
    int32_t  platform_offset;          /* +92 -> JcmStrRef[] */
} JcmPsdStation;                       /* 96 bytes */

#ifdef __cplusplus
static_assert(sizeof(JcmPsdStationInterchange)     == 32, "JcmPsdStationInterchange layout changed");
static_assert(sizeof(JcmPsdStationConnectingGroup) == 16, "JcmPsdStationConnectingGroup layout changed");
static_assert(sizeof(JcmPsdStation)                == 96, "JcmPsdStation layout changed");
#endif

typedef struct JcmLiftFloor {
    int32_t index;
    uint8_t current_floor, target_floor;
    uint8_t _pad0[2];
    double position[3];
    int32_t number_offset, number_len;
    int32_t description_offset, description_len;
} JcmLiftFloor;

typedef struct JcmLiftSnapshot {
    int64_t id, game_time_millis, in_game_time;
    double position[3], offset[3];
    double width, height, depth;
    double angle_degrees, angle_radians, door_value;
    int32_t direction;
    uint8_t should_render, double_sided, player_riding;
    /* v15 (ABI 15): the client world's weather state — 0 clear, 1 rain,
       2 thunder — mirroring LiftWrapper.getWeather(); 0 without a world.
       Former _pad0; pure padding in every ABI<=14 layout. */
    uint8_t weather;
    int32_t floor_count, floor_offset;
} JcmLiftSnapshot;

/* Mirrors EyecandyBlockEntityWrapper. */
typedef struct JcmEyecandySnapshot {
    int64_t  block_pos[3];
    int64_t  game_time_millis;
    int64_t  in_game_time;
    float    translate[3];
    float    rotate[3];
    uint8_t  full_brightness;
    uint8_t  facing;              /* 0..5 like MC Direction */
    uint8_t  crosshair_target;
    /* v15 (ABI 15): the client world's weather state — 0 clear, 1 rain,
       2 thunder — mirroring EyecandyBlockEntityWrapper.getWeather(); 0
       without a world. Former _pad0; pure padding in every ABI<=14
       layout. */
    uint8_t  weather;
    int32_t  redstone_level;      /* 0..15 */
    int32_t  model_id_offset;     /* UTF-8 into pool */
    int32_t  model_id_len;
    uint32_t block_use_events;    /* bitmask: pending onBlockUse events */
    int32_t  _pad1;
} JcmEyecandySnapshot;

/* ------------------------------------------------------------------ */
/* ABI 16: level crossing / fare machine / announcement snapshots      */
/*                                                                     */
/* The three new script kinds of ABI 16, driven by the JCM block-script */
/* bindings. Same offset convention as the rest of the snapshot        */
/* family: every *_offset is a byte offset relative to the START of    */
/* the snapshot blob (the pointer passed as JcmFrameInput.snapshot).   */
/* All three anchor on FangSu blocks and are inert without that addon; */
/* the hosts still marshal valid zeroed/empty snapshots in that case   */
/* (fangsu_present = 0), so a module always reads defined data.        */
/* ------------------------------------------------------------------ */

/* One approaching train at a level crossing — the host derives the pool
   from the client vehicle table (horizontal distance to the crossing,
   speed, arrival estimate). 64 bytes, 8-aligned for pools. */
typedef struct JcmCrossingApproach {
    int64_t  vehicle_id;
    int64_t  route_id;
    int64_t  arrival_millis;     /* host-corrected clock, 0 = unknown */
    double   distance_blocks;    /* horizontal distance, -1 = unknown */
    double   speed_kmh;
    double   seconds_to_arrival; /* -1 = unknown */
    int32_t  car_count;
    int32_t  destination_offset; /* UTF-8 into string pool, "" = unknown */
    int32_t  destination_len;
    int32_t  _pad0;              /* keeps 8-alignment in pools */
} JcmCrossingApproach;           /* 64 bytes */

/* The level crossing snapshot: the bound block's position, the primary
   track direction (from FangSu's geometry snapshot when available), the
   host-derived warning state and barrier target, and the approaching
   train pool. 72 bytes. */
typedef struct JcmLevelCrossingSnapshot {
    int64_t  block_pos[3];
    int64_t  game_time_millis;
    int64_t  in_game_time;
    double   track_yaw_degrees;  /* primary track yaw, -1 = unknown */
    int32_t  approach_count;     /* JcmCrossingApproach[] */
    int32_t  approach_offset;
    int32_t  string_pool_offset;
    int32_t  string_pool_len;
    uint8_t  warning_state;      /* 0 idle, 1 warning (train approaching) */
    uint8_t  barrier_target;     /* 0 open (raised), 1 closed (lowered) */
    uint8_t  weather;            /* ABI 15 semantics: 0/1/2 */
    uint8_t  fangsu_present;     /* 1 = the bound block is FangSu's */
    uint8_t  _pad0[4];
} JcmLevelCrossingSnapshot;      /* 72 bytes */

/* The fare machine snapshot (ticket barrier or ticket machine): the
   bound block's position, the barrier state (open flag + the host's
   time-derived wing animation value), the configured fares, the client
   player's mtr_balance scoreboard value and the nearest platform's
   arrivals (congestion / prompt content). 96 bytes. */
typedef struct JcmFareMachineSnapshot {
    int64_t  block_pos[3];
    int64_t  game_time_millis;
    int64_t  in_game_time;
    double   door_value;        /* wing animation 0 (open) .. 1 (closed) */
    int32_t  fare_type;         /* 0 zone-based (MTR), 1 flat fare */
    int32_t  fare_value;        /* flat fare price (fare_type 1) */
    int32_t  player_balance;    /* client player's scoreboard, -1 unknown */
    int32_t  arrival_count;     /* JcmArrival[] at the nearest platform */
    int32_t  arrival_offset;
    int32_t  station_name_offset; /* UTF-8 into string pool, "" = none */
    int32_t  station_name_len;
    int32_t  string_pool_offset;
    int32_t  string_pool_len;
    uint8_t  open;              /* barrier currently open */
    uint8_t  exit_side;         /* 1 = exit side (zone fares) */
    uint8_t  facing;            /* 0..5 MC Direction */
    uint8_t  machine_type;      /* 0 barrier, 1 ticket machine */
    uint8_t  weather;           /* ABI 15 semantics: 0/1/2 */
    uint8_t  fangsu_present;    /* 1 = the bound block is FangSu's */
    uint8_t  _pad0[6];
} JcmFareMachineSnapshot;       /* 96 bytes */

/* One arrival entry of the announcement snapshot — the compact fields an
   announcement script needs (identity, timing, destination). 56 bytes. */
typedef struct JcmAnnounceArrival {
    int64_t  arrival_millis;    /* host-corrected clock */
    int64_t  departure_millis;
    int64_t  route_id;
    int64_t  platform_id;
    int32_t  car_count;
    uint8_t  realtime;
    uint8_t  terminating;
    uint8_t  flags;             /* MTR_ARRIVAL_FLAG_* (express / hidden) */
    uint8_t  _pad0;
    int32_t  destination_offset; /* UTF-8 into string pool */
    int32_t  destination_len;
    int32_t  route_name_offset;
    int32_t  route_name_len;
} JcmAnnounceArrival;           /* 56 bytes */

/* The announcement speaker snapshot: the bound block's position, the
   speaker's route/platform bindings (int64[2] pairs), its lead seconds
   and template identity, plus the arrival pool for every bound
   platform. 88 bytes. */
typedef struct JcmAnnouncementSnapshot {
    int64_t  block_pos[3];
    int64_t  game_time_millis;
    int64_t  in_game_time;
    int32_t  lead_seconds;      /* configured lead time, 1..180 */
    int32_t  binding_count;     /* int64[2] pairs at binding_offset:
                                   (route_id, platform_id) */
    int32_t  binding_offset;
    int32_t  arrival_count;     /* JcmAnnounceArrival[] */
    int32_t  arrival_offset;
    int32_t  template_offset;   /* UTF-8 template id, "" = unset */
    int32_t  template_len;
    int32_t  variant_offset;    /* UTF-8 variant, "" = unset */
    int32_t  variant_len;
    int32_t  string_pool_offset;
    int32_t  string_pool_len;
    uint8_t  all_stops;         /* announce non-full services too */
    uint8_t  weather;           /* ABI 15 semantics: 0/1/2 */
    uint8_t  fangsu_present;    /* 1 = the bound block is FangSu's */
    uint8_t  _pad0;
} JcmAnnouncementSnapshot;      /* 88 bytes */

#ifdef __cplusplus
static_assert(sizeof(JcmCrossingApproach)      == 64, "JcmCrossingApproach layout changed");
static_assert(sizeof(JcmLevelCrossingSnapshot) == 72, "JcmLevelCrossingSnapshot layout changed");
static_assert(sizeof(JcmFareMachineSnapshot)   == 96, "JcmFareMachineSnapshot layout changed");
static_assert(sizeof(JcmAnnounceArrival)       == 56, "JcmAnnounceArrival layout changed");
static_assert(sizeof(JcmAnnouncementSnapshot)  == 88, "JcmAnnouncementSnapshot layout changed");
#endif

/* Generic envelope the host passes in; kind selects the snapshot union. */
typedef struct JcmFrameInput {
    uint32_t abi_version;
    int32_t  resource_kind;      /* MtrResourceKind */
    const void* snapshot;        /* one of Jcm*Snapshot */
    void*    state;              /* persistent per-instance block */
    size_t   state_size;
    /* host services callable from the script thread */
    const struct JcmHostServices* host;
} JcmFrameInput;

/* ------------------------------------------------------------------ */
/* Frame output: flat draw-call array + auxiliary arenas               */
/* ------------------------------------------------------------------ */

typedef struct JcmFrameOutput {
    int32_t  record_count;
    int32_t  _pad0;
    int64_t  records_len;     /* total bytes of the sequential record stream */
    int64_t  matrix_arena_len;  /* float stream length, in bytes */
    int64_t  string_arena_len;  /* UTF-8 stream, in bytes */
    int64_t  pixel_arena_len;   /* BGRA8 stream, in bytes */
    int64_t  float_arena_len;   /* float stream (voxel boxes), in bytes */
    /* Actual arena buffers (host reads, then recycles the frame) */
    const void* records;      /* JcmRecordHeader stream, walk by record_size */
    const float* matrix_arena;
    const char* string_arena;
    const uint8_t* pixel_arena;
    const float* float_arena;
    /* ABI 9: full capacities of the arenas behind the pointers above. The
       host builds ONE ByteBuffer per arena and rewinds its limit every
       frame instead of allocating five fresh wrapper objects per frame.
       Entries of 0 mean "unknown" (pre-ABI-9 module); the host then wraps
       at the exact length like before. */
    int64_t  records_capacity;
    int64_t  matrix_arena_capacity;
    int64_t  string_arena_capacity;
    int64_t  pixel_arena_capacity;
    int64_t  float_arena_capacity;
} JcmFrameOutput;

/* ------------------------------------------------------------------ */
/* Host services (functions the script may call while rendering)      */
/* ------------------------------------------------------------------ */

typedef struct JcmFontMetrics {
    double width;
    double ascent;
    double descent;
    double height;
} JcmFontMetrics;

struct JcmHostServices {
    void*    user;
    /* Model management: host-side handles mirror ModelJS handles. */
    int32_t (*acquire_model)(void* user, const char* model_json_path);
    void    (*release_model)(void* user, int32_t handle);
    /* GraphicsTexture lifecycle mirrors GraphicsTexture.java. */
    int32_t (*create_texture)(void* user, int32_t w, int32_t h);
    void    (*release_texture)(void* user, int32_t handle);
    /* Host TTF rasterization fallback (CJK etc.), writes BGRA8 into
       the provided buffer. Returns rows written, or -1 if the host
       font does not cover the codepoints (script should fall back
       to the built-in bitmap font). */
    int32_t (*rasterize_text)(void* user, const char* utf8, int32_t len,
                              int32_t x, int32_t y, int32_t max_w,
                              uint8_t r, uint8_t g, uint8_t b,
                              uint8_t* pixel_out, int32_t out_w, int32_t out_h);
    /* Logging mirrors console.log / console.error. */
    void    (*log)(void* user, int32_t level, const char* utf8, int32_t len);

    /* ---- v4 (ABI 4): host-built textured quad --------------------------
       Ports the JS `new DisplayHelper(slotCfg)` model construction.

       The JS pack declares a slot as a 4-vertex polygon plus a texArea;
       DisplayHelper turns that into a RawMeshBuilder(4) quad whose UVs
       map the texArea onto the polygon, and the host uploads it through
       ModelManagerJS/ModelJS.  Native scripts do the same by handing the
       4 model-space vertices to the host, which owns mesh + texture
       lifetime and returns an opaque model handle usable with
       VehicleContext::draw_car_model().

       Vertices are MODEL SPACE (same numbers as the JS `pos` array, in
       order v0→v1→v2→v3 and counter-clockwise seen from the viewer).
       UVs follow the JS convention: (0,0) top-left of the TEXTURE (not
       of texArea — the script maps texArea itself), y growing DOWN.

       `texture_handle` is a handle from create_texture(); the host
       re-reads that GraphicsTexture every frame, so the script only has
       to paint + upload it.

       Returns a model handle, or -1 when the host cannot build one
       (headless drivers) — scripts must then skip the draw instead of
       passing -1 to draw_car_model(). */
    int32_t (*acquire_quad_model)(void* user, const float* vertices_xyz,
                                  const float* uv, int32_t vertex_count,
                                  int32_t render_stage, int32_t texture_handle);

    /* ABI 7: same resource fonts, FontMetrics and drawString semantics as
       JavaScript Graphics2D. font_resource is a namespaced resource ID.
       Sizes and baseline positions are logical coordinates; the host applies
       canvas scale and optional horizontal compression without fitting glyphs
       into square cells. Returns 0 on success, -1 when unavailable. */
    int32_t (*measure_font_text)(void* user, const char* font_resource,
                                const char* utf8, int32_t len, double size,
                                double scale_x, double scale_y, JcmFontMetrics* out);
    int32_t (*draw_font_text)(void* user, const char* font_resource,
                             const char* utf8, int32_t len, double size,
                             double x, double baseline, double scale_x,
                             double scale_y, double compress_x, uint32_t argb,
                             int32_t clip_x0, int32_t clip_y0,
                             int32_t clip_x1, int32_t clip_y1,
                             uint8_t* pixels, int32_t width, int32_t height,
                             int32_t* dirty_bounds); /* x0,y0,x1,y1, exclusive */

    /* ABI 8: direct access to Java scripting APIs. UTF-8 JSON result remains
       valid on this thread until the next invocation; no Rhino evaluation. */
    const char* (*invoke_api)(void* user, const char* request, int32_t length,
                             int32_t* result_length);

    /* ---- ABI 10: deferred reclamation (off-JVM-thread free) --------------

       Hands a DEAD native block to the host's background reclaimer thread.
       Use this instead of a synchronous free()/operator delete for any
       non-trivial block that dies inside mtrCreate/mtrRender/mtrDispose:
       those entry points run on a JVM-owned thread, and a multi-megabyte
       free (arena shrink, buffer teardown) bills its full cost to the
       frame — and a Java thread that is inside native code additionally
       blocks on any GC safepoint at the call's exit boundary, so long
       native work turns into whole-JVM jitter.

       Contract (the module MUST satisfy all of it):
         - `pointer` was allocated with malloc() and is currently owned by
           the caller (or nullptr, which the hook MUST ignore);
         - the block is trivially destructible (no C++ object with a
           destructor lives in it — run module destructors first);
         - NO thread reads or writes the block after this call, including
           the host's Java-side replay of the CURRENT frame. In practice:
           defer only blocks that became dead BEFORE mtrRender filled the
           output arenas that the host is about to read.
         - `size` is informational (the host may use it for stats).

       NULL hook: host predates ABI 10 — free synchronously, exactly as
       before. The SDK's FrameRecorder follows this rule for its pixel
       arena shrink, so a module only needs this hook to benefit if it
       frees its OWN large buffers inside render(). */
    void (*defer_free)(void* user, void* pointer, size_t size);
};

/* ------------------------------------------------------------------ */
/* Module exports — every native script library defines these four.    */
/* ------------------------------------------------------------------ */

/* Returns MTR_NATIVE_ABI_VERSION. Host refuses mismatches. */
MTR_NATIVE_EXPORT uint32_t mtrNativeAbiVersion(void);

/* "vehicle" | "pids" | "eyecandy" | "lift" | "psd" (ABI 12) |
   "level_crossing" | "fare_machine" | "announcement" (ABI 16). */
MTR_NATIVE_EXPORT const char* mtrScriptType(void);

/* ABI 17 note for vehicle scripts: a module whose id is named by a
   vehicle's "door_animation_type" is driven through mtrRender exactly like
   any vehicle script, but its snapshot additionally carries the door-leaf
   table (JcmDoorLeafTable at JCM_VEHICLE_DOOR_TABLE_OFFSET). It answers
   per leaf with JCM_DOOR_OFFSET records — see VehicleContext::
   set_door_offset / VehicleScript::door_animation in the SDK. */

/* Script id, e.g. "example:vehicle_status". Must match mtr_custom_resources.json. */
MTR_NATIVE_EXPORT const char* mtrScriptId(void);

/* Lifecycle. Return 0 on success, non-zero error code.
   - mtrCreate:  called once per instance before the first render.
   - mtrRender:  called every frame; fill *out (host-owned frame slots).
   - mtrDispose: called when the instance is invalidated.
   The host serializes calls per instance on one background thread,
   mirroring JCM's per-script single-thread executor. */
MTR_NATIVE_EXPORT int32_t mtrCreate(const JcmFrameInput* in);
MTR_NATIVE_EXPORT int32_t mtrRender(const JcmFrameInput* in, JcmFrameOutput* out);
MTR_NATIVE_EXPORT int32_t mtrDispose(const JcmFrameInput* in);

/* Per-instance state block size: the host allocates one block of this
   size per script instance (mirrors the per-instance `state` JS object
   JCM creates for each ScriptInstance).

   ★ The block's contents must be treated as UNINITIALISED. A zero-filled
   block is NOT a valid object for a State type with a non-trivial default
   constructor (std::string, std::vector, ...): libstdc++'s std::string
   stores its buffer pointer inline (SSO), so a zeroed one dereferences
   null and segfaults — MSVC's layout happens to tolerate it, which is why
   this went unnoticed on Windows. The host MUST therefore call mtrInit()
   before the first mtrCreate()/mtrRender(). */
MTR_NATIVE_EXPORT size_t mtrStateSize(void);

/* Construct the State object inside the host's block (placement new).
   Call ONCE per instance, right after allocating the block and before
   any other entry point. Optional: hosts that cannot call it (older
   builds, third-party drivers) may omit it — the module then constructs
   lazily on the first create/render, which is equally correct, just
   slightly later. Added in ABI 6. */
MTR_NATIVE_EXPORT void mtrInit(const JcmFrameInput* in);

#ifdef __cplusplus
} /* extern "C" */
#endif

#endif /* MTR_NATIVE_H */
