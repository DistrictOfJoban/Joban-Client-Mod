package com.lx862.mtrscripting.mod.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lx862.jcm.nativeapi.NativeScriptManager;
import com.lx862.mtrscripting.core.primitive.ParsedScript;
import com.lx862.mtrscripting.mod.MTRScriptingModClient;
import com.lx862.mtrscripting.mod.impl.mtr.vehicle.VehicleDataCache;
import com.lx862.mtrscripting.mod.impl.mtr.vehicle.VehicleScriptContext;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class VehicleResourceProvider implements ScriptResourceProvider {
    private final Map<String, VehicleScriptConfiguration> vehicleScripts = new HashMap<>();
    private final Map<String, String> vehicleScriptIds = new HashMap<>();
    /* Yanyang: script-driven door animation — the per-vehicle
       "door_animation_type" value (a vehicleScripts entry id) replaces MTR's
       built-in STANDARD / CONSTANT / PLUG_* curves for every door part of
       that vehicle. Same script registry and reading logic as scriptId. */
    private final Map<String, String> doorAnimationScriptIds = new HashMap<>();
    /* Yanyang: per-vehicle door timings in ms ({open, close}) — "door_animation_time".
       They drive the client door-value ramp AND the server's departure hold
       (see DoorAnimationTiming), so a custom closing animation finishes before
       the train leaves. Independent of door_animation_type: a pack may just want
       slower or faster built-in doors. */
    private final Map<String, int[]> doorAnimationTimes = new HashMap<>();
    private final List<String> vehiclesWithDisplayCubeHidden = new ObjectArrayList<>();

    @Override
    public void parseCustom() {
    }

    @Override
    public void parseMtrResources(JsonObject rootObject, boolean isLegacyResource) {
        final JsonElement vehicleElement = isLegacyResource ? rootObject.get("custom_trains") : rootObject.get("vehicles");
        if(vehicleElement != null) {
            if(isLegacyResource) { // MTR 3
                final JsonObject vehicleObject = vehicleElement.getAsJsonObject();
                for (Map.Entry<String, JsonElement> map : vehicleObject.entrySet()) {
                    String baseId = "mtr_custom_train_" + map.getKey();
                    try {
                        JsonObject vehicleResource = map.getValue().getAsJsonObject();
                        if(vehicleResource.has("script_id")) { // Referencing a (presumably already-parsed) script entry defined in MTR 4 format
                            String scriptIdOverride = vehicleResource.get("script_id").getAsString();
                            vehicleScriptIds.put(baseId + "_cab_1", scriptIdOverride);
                            vehicleScriptIds.put(baseId + "_cab_2", scriptIdOverride);
                            vehicleScriptIds.put(baseId + "_cab_3", scriptIdOverride);
                            vehicleScriptIds.put(baseId + "_trailer", scriptIdOverride);
                        } else {
                            ParsedScript parsedScript = ScriptResourceProvider.tryParseScript(baseId, "vehicle", "Vehicle", vehicleResource, false, true);
                            /* Yanyang: same fix as the MTR 4 path above — a
                               native-only entry (language=cpp or native
                               script_files entries) must still be registered
                               so NativeVehicleDriver finds its configuration
                               and the script id mapping; a mixed entry
                               registers both sides. */
                            if (parsedScript != null || NativeScriptManager.isLoaded(baseId)) {
                                vehicleScripts.put(baseId, new VehicleResourceProvider.VehicleScriptConfiguration(parsedScript, VehicleScriptContext.DataFetchMode.MANDATORY));
                                vehicleScriptIds.put(baseId + "_cab_1", baseId);
                                vehicleScriptIds.put(baseId + "_cab_2", baseId);
                                vehicleScriptIds.put(baseId + "_cab_3", baseId);
                                vehicleScriptIds.put(baseId + "_trailer", baseId);
                            }
                        }

                        // Allow hiding display cube, so scripts can render their own, even with MTR's built-in model
                        boolean shouldHideDisplayCube = vehicleResource.has("hide_display_cube") && vehicleResource.get("hide_display_cube").getAsBoolean();
                        if(shouldHideDisplayCube) {
                            vehiclesWithDisplayCubeHidden.add(baseId + "_cab_1");
                            vehiclesWithDisplayCubeHidden.add(baseId + "_cab_2");
                            vehiclesWithDisplayCubeHidden.add(baseId + "_cab_3");
                            vehiclesWithDisplayCubeHidden.add(baseId + "_trailer");
                        }

                        if(vehicleResource.has("door_animation_type")) {
                            String doorScriptId = vehicleResource.get("door_animation_type").getAsString();
                            doorAnimationScriptIds.putIfAbsent(baseId + "_cab_1", doorScriptId);
                            doorAnimationScriptIds.putIfAbsent(baseId + "_cab_2", doorScriptId);
                            doorAnimationScriptIds.putIfAbsent(baseId + "_cab_3", doorScriptId);
                            doorAnimationScriptIds.putIfAbsent(baseId + "_trailer", doorScriptId);
                        }

                        if(vehicleResource.has("door_animation_time")) {
                            final int[] timing = parseDoorAnimationTime(baseId, vehicleResource.get("door_animation_time"));
                            if (timing != null) {
                                doorAnimationTimes.putIfAbsent(baseId + "_cab_1", timing);
                                doorAnimationTimes.putIfAbsent(baseId + "_cab_2", timing);
                                doorAnimationTimes.putIfAbsent(baseId + "_cab_3", timing);
                                doorAnimationTimes.putIfAbsent(baseId + "_trailer", timing);
                            }
                        }
                    } catch (Exception e) {
                        ScriptResourceProvider.logError("parsing legacy vehicle script '" + baseId + "' in mtr_custom_resources.json", e);
                    }
                }
            } else { // MTR 4
                final JsonElement vehicleScriptsElement = rootObject.get("vehicleScripts");
                final JsonArray vehiclesArray = vehicleElement.getAsJsonArray();

                for(JsonElement vehicleEntry : vehiclesArray) {
                    try {
                        JsonObject vehicleObject = vehicleEntry.getAsJsonObject();
                        String baseId = vehicleObject.get("id").getAsString();
                        if(vehicleObject.has("scriptId")) { // For MTR 4, we put all scripting related fields into a sub-entry
                            vehicleScriptIds.put(baseId, vehicleObject.get("scriptId").getAsString());
                        }

                        boolean shouldHideDisplayCube = vehicleObject.has("hideDisplayParts") && vehicleObject.get("hideDisplayParts").getAsBoolean();
                        if(shouldHideDisplayCube) {
                            vehiclesWithDisplayCubeHidden.add(baseId);
                        }

                        /* Yanyang: script-driven door animation. The value names a
                           vehicleScripts entry (JS, C++ or mixed) exactly like
                           scriptId does; the script's getDoorAnimation /
                           door_animation hook then owns every door leaf of this
                           vehicle instead of the part's doorAnimationType. */
                        if(vehicleObject.has("door_animation_type")) {
                            String doorScriptId = vehicleObject.get("door_animation_type").getAsString();
                            if(doorScriptId != null && !doorScriptId.isEmpty()) {
                                doorAnimationScriptIds.put(baseId, doorScriptId);
                            }
                        }

                        /* Yanyang: open / close durations in ms — either one number
                           for both or {"open": ms, "close": ms}. Clamped to
                           [DoorAnimationTiming.MIN_MOVE_TIME, MAX_MOVE_TIME]. */
                        if(vehicleObject.has("door_animation_time")) {
                            final int[] timing = parseDoorAnimationTime(baseId, vehicleObject.get("door_animation_time"));
                            if (timing != null) {
                                doorAnimationTimes.put(baseId, timing);
                            }
                        }
                    } catch (Exception e) {
                        /* Per-entry isolation: one malformed entry used to abort
                           the whole loop AND every remaining provider of this
                           pack file (the exception escaped to the per-file catch
                           in MtrScriptingResourceManager). */
                        ScriptResourceProvider.logError("parsing vehicle entry in mtr_custom_resources.json (entry skipped)", e);
                    }
                }

                if(vehicleScriptsElement != null) {
                    JsonArray scriptArray = vehicleScriptsElement.getAsJsonArray();

                    for(JsonElement entryElement : scriptArray) {
                      try {
                        JsonObject scriptObject = entryElement.getAsJsonObject();
                        String scriptEntryId = scriptObject.get("id").getAsString();
                        boolean forceLoad = scriptObject.has("forceLoad") && scriptObject.get("forceLoad").getAsBoolean();
                        boolean entryReferenced = vehicleScriptIds.values().stream().anyMatch(e -> e.equals(scriptEntryId))
                                || doorAnimationScriptIds.values().stream().anyMatch(e -> e.equals(scriptEntryId));

                        if(entryReferenced || forceLoad) {
                            ParsedScript parsedScript = ScriptResourceProvider.tryParseScript(scriptEntryId, "vehicle", "Vehicle", scriptObject, true, false);
                            VehicleScriptContext.DataFetchMode dataFetchMode = scriptObject.has("dataFetchMode") ? VehicleScriptContext.DataFetchMode.valueOf(scriptObject.get("dataFetchMode").getAsString()) : VehicleScriptContext.DataFetchMode.SKIP;
                            /* Yanyang: tryParseScript returns null when the
                               entry has no JavaScript part — a pure C++ entry
                               (native scriptLocations entries / language=cpp)
                               or a JS entry that failed to parse — so the old
                               `parsedScript != null` guard silently dropped
                               native scripts from this registry. That made
                               NativeVehicleDriver.renderOne() bail at its
                               getVehicleScript() lookup and nothing was ever drawn
                               — the pack's dataFetchMode/declaration live in this
                               same entry, so it has to be recorded either way.
                               A null parsedScript is the marker for "native-only,
                               drive it through NativeScriptManager"; MIXED
                               entries (JS + C++ under one id) register both
                               sides and each render pipeline drives its part. */
                            if (parsedScript != null || NativeScriptManager.isLoaded(scriptEntryId)) {
                                vehicleScripts.put(scriptEntryId, new VehicleResourceProvider.VehicleScriptConfiguration(parsedScript, dataFetchMode));
                            }
                        } else {
                            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Skip parsing vehicle scripts \"{}\", which is not referenced by any vehicle!", scriptEntryId);
                        }
                      } catch (Exception e) {
                        /* e.g. unknown dataFetchMode value, invalid identifier
                           chars, non-string scriptLocations entries. */
                        ScriptResourceProvider.logError("parsing vehicle script entry '" + safeId(entryElement) + "' in mtr_custom_resources.json (entry skipped)", e);
                      }
                    }
                }
            }
        }
    }

    @Override
    public void validate() {
        // Vehicle validation
        for(Map.Entry<String, String> vehicleEntry : vehicleScriptIds.entrySet()) {
            String entryId = vehicleEntry.getKey();
            String scriptEntryId = vehicleEntry.getValue();

            if(!vehicleScripts.containsKey(scriptEntryId)) {
                /* Yanyang: native-only ids never enter the JS registry — they
                   are driven by NativeScriptManager (mixed ids are registered
                   above, with their ParsedScript). */
                if(NativeScriptManager.isLoaded(scriptEntryId)) {
                    continue;
                }
                if(NativeScriptManager.isSkipped(scriptEntryId)) {
                    MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Vehicle native script \"{}\" is skipped on this platform ({}) — see the earlier nativeLibrary hint.", scriptEntryId, NativeScriptManager.getPlatformKeyExact());
                    continue;
                }
                MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Vehicle script \"{}\" is either missing or failed to load! (Used by vehicle {})", scriptEntryId, entryId);
            }
        }

        /* Door animation scripts: same contract as above, phrased for the
           door_animation_type reference so a mis-typed id is attributable. */
        for(Map.Entry<String, String> vehicleEntry : doorAnimationScriptIds.entrySet()) {
            String entryId = vehicleEntry.getKey();
            String scriptEntryId = vehicleEntry.getValue();
            VehicleScriptConfiguration doorConfig = vehicleScripts.get(scriptEntryId);
            if(doorConfig != null) {
                if(doorConfig.parsedScript() != null && !doorConfig.parsedScript().hasDoorAnimation()) {
                    MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation script \"{}\" (door_animation_type of vehicle {}) defines no getDoorAnimation(ctx, state, vehicle, door) function — its doors keep the built-in curve.", scriptEntryId, entryId);
                }
                continue;
            }
            if(NativeScriptManager.isLoaded(scriptEntryId)) {
                continue;
            }
            if(NativeScriptManager.isSkipped(scriptEntryId)) {
                MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation native script \"{}\" is skipped on this platform ({}) — see the earlier nativeLibrary hint.", scriptEntryId, NativeScriptManager.getPlatformKeyExact());
                continue;
            }
            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Door animation script \"{}\" is either missing or failed to load! (door_animation_type of vehicle {})", scriptEntryId, entryId);
        }
    }

    @Override
    public void reset() {
        vehicleScripts.clear();
        vehicleScriptIds.clear();
        doorAnimationScriptIds.clear();
        doorAnimationTimes.clear();
        vehiclesWithDisplayCubeHidden.clear();
        VehicleDataCache.clearData();
    }

    /**
     * "door_animation_time": 2000  or  {"open": 2000, "close": 1400}  → {open, close} (clamped).
     * Null (with a log line) when the value is not a number / object.
     */
    private static int[] parseDoorAnimationTime(String vehicleId, JsonElement element) {
        int open, close;
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            open = close = element.getAsInt();
        } else if (element.isJsonObject()) {
            final JsonObject object = element.getAsJsonObject();
            final JsonElement openElement = object.has("open") ? object.get("open") : null;
            final JsonElement closeElement = object.has("close") ? object.get("close") : null;
            if ((openElement == null || !openElement.getAsJsonPrimitive().isNumber()) && (closeElement == null || !closeElement.getAsJsonPrimitive().isNumber())) {
                MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Vehicle {}: "door_animation_time" must be a number or an object with numeric "open" / "close" — ignoring it.", vehicleId);
                return null;
            }
            final int fallback = com.lx862.jcm.mod.data.DoorAnimationTiming.DEFAULT_MOVE_TIME;
            open = openElement != null && openElement.getAsJsonPrimitive().isNumber() ? openElement.getAsInt() : fallback;
            close = closeElement != null && closeElement.getAsJsonPrimitive().isNumber() ? closeElement.getAsInt() : fallback;
        } else {
            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Vehicle {}: "door_animation_time" must be a number or an object with numeric "open" / "close" — ignoring it.", vehicleId);
            return null;
        }
        final int clampedOpen = com.lx862.jcm.mod.data.DoorAnimationTiming.clamp(open);
        final int clampedClose = com.lx862.jcm.mod.data.DoorAnimationTiming.clamp(close);
        if (clampedOpen != open || clampedClose != close) {
            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Vehicle {}: "door_animation_time" {} / {} ms is outside [{}, {}] — clamped to {} / {} ms.", vehicleId, open, close,
                    com.lx862.jcm.mod.data.DoorAnimationTiming.MIN_MOVE_TIME, com.lx862.jcm.mod.data.DoorAnimationTiming.MAX_MOVE_TIME, clampedOpen, clampedClose);
        }
        return new int[] {clampedOpen, clampedClose};
    }

    public VehicleResourceProvider.VehicleScriptConfiguration getVehicleScript(String scriptEntryId) {
        return vehicleScripts.get(scriptEntryId);
    }

    public String getVehicleScriptEntryId(String str) {
        return vehicleScriptIds.getOrDefault(str, str);
    }

    /**
     * Script entry id driving the door animation of the given vehicle id, or
     * null when the vehicle uses MTR's built-in doorAnimationType curves.
     */
    public String getDoorAnimationScriptEntryId(String vehicleId) {
        return doorAnimationScriptIds.get(vehicleId);
    }

    public boolean hasDoorAnimationScripts() {
        return !doorAnimationScriptIds.isEmpty();
    }

    public boolean hasDoorAnimationTimes() {
        return !doorAnimationTimes.isEmpty();
    }

    /** {open, close} door durations in ms declared for this vehicle id, or null when it keeps MTR's 3200 ms. */
    public int[] getDoorAnimationTime(String vehicleId) {
        return doorAnimationTimes.get(vehicleId);
    }

    /** Vehicle id → {open, close} — the complete "door_animation_time" table (for the timing registry / server sync). */
    public Map<String, int[]> getDoorAnimationTimes() {
        return doorAnimationTimes;
    }

    public boolean shouldHideDisplayParts(String vehicleId) {
        return vehiclesWithDisplayCubeHidden.contains(vehicleId);
    }

    public record VehicleScriptConfiguration(ParsedScript parsedScript, VehicleScriptContext.DataFetchMode dataFetchMode) {}

    static String safeId(JsonElement entryElement) {
        try {
            JsonObject o = entryElement.getAsJsonObject();
            return o != null && o.has("id") ? o.get("id").getAsString() : "?";
        } catch (Exception e) {
            return "?";
        }
    }
}
