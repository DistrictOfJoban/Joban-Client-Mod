package com.lx862.mtrscripting.mod.impl.mtr.vehicle;

import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.jcm.mod.registry.Networking;
import com.lx862.mtrscripting.mod.MTRScriptingModClient;
import com.lx862.mtrscripting.mod.impl.mtr.MTRDatasetHolder;
import com.lx862.mtrscripting.mod.network.packet.data.RequestMTRDataC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.data.RequestStopsDataC2SPacket;
import org.mtr.core.data.*;
import org.mtr.mod.client.MinecraftClientData;
import org.mtr.mod.data.VehicleExtension;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A custom place to store MTR data requested by scripts
 * Required as {@link MinecraftClientData} will strip out non-nearby data.
 */
public class VehicleDataCache {
    public static final MTRDatasetHolder mtrData = new MTRDatasetHolder();
    /* Yanyang: written on the render thread (request markers), the packet
       thread (answers) and the main thread (vehicle dispose) — synchronized
       views. (An answered entry is simply present; there are no more null
       markers — see PendingRequest.) */
    private static final Map<Long, SimplifiedStopsData> vehicleStopsCache = java.util.Collections.synchronizedMap(new HashMap<>());

    /* Data transfer counter to diagnose network usage in Debug Overlay */
    public static long stopsDataByteCounter;
    public static long mtrDataByteCounter;

    /**
     * Built {@link VehicleWrapper.StopsData} per vehicle, reused across frames.
     *
     * <p>Both the JS and the native render pipelines used to rebuild every Stop,
     * RouteInterchange and backing list on EVERY frame even though the underlying
     * SimplifiedStopsData and dataset are stable — several hundred short-lived
     * objects per vehicle per frame, which showed up as a young-gen GC pause at
     * a fixed period (the reported "every 500ms stutter"). The cache keeps the
     * built object graph until either the synced stops payload or the dataset
     * revision changes, then rebuilds once.
     */
    private static final Map<Long, BuiltStops> builtStopsCache = java.util.Collections.synchronizedMap(new HashMap<>());

    private static final class BuiltStops {
        VehicleWrapper.StopsData data;
        SimplifiedStopsData source;
        long sourceRevision;
        /* Detail completeness of the built graph (station / platform / route /
           siding objects resolved). While incomplete the render path keeps
           asking the server for the missing ids with backoff — see
           requestMissingDetails. Ids of 0 are never fetchable and are not
           counted as missing. */
        boolean detailsComplete = true;
        final List<Long> missingStationIds = new ArrayList<>();
        final List<Long> missingSidingIds = new ArrayList<>();
        final List<Long> missingRouteIds = new ArrayList<>();
        final List<Long> missingPlatformIds = new ArrayList<>();
    }

    /* ------------------------------------------------------------------ */
    /* Request bookkeeping — join / far-teleport recovery                  */
    /* ------------------------------------------------------------------ */

    /**
     * In-flight request marker with retry timing.
     *
     * <p>The old code marked a vehicle as "requested" with a null marker and
     * never sent again. That is fine while the server answers every request,
     * but it does not: right after joining the world or after a far teleport
     * the first renderable frame fires the request while the server cannot
     * resolve it yet (siding / depot / vehicle not found from the ids the
     * client has at that instant, the simulator still starting up, an
     * exception while compiling the route, or fetching disabled by config).
     * The server then drops the request without an answer and the client stays
     * on the limited, client-assembled stop list (every {@code distance == -1})
     * until the scripts are reloaded — a reload being the only path that called
     * {@link #clearData()}.
     *
     * <p>Every request now carries a deadline. An unanswered one is re-sent with
     * exponential backoff ({@link #RETRY_BASE_NANOS} doubling up to
     * {@link #RETRY_MAX_NANOS}); a changed siding id re-sends immediately.
     */
    private static final class PendingRequest {
        long sidingId = Long.MIN_VALUE;
        long sentAtNanos;
        long timeoutNanos;
        int attempts;
    }

    private static final Map<Long, PendingRequest> pendingStopsRequests = java.util.Collections.synchronizedMap(new HashMap<>());
    private static final Map<Long, PendingRequest> pendingDetailsRequests = java.util.Collections.synchronizedMap(new HashMap<>());
    private static final long RETRY_BASE_NANOS = 2_000_000_000L;
    private static final long RETRY_MAX_NANOS = 30_000_000_000L;

    private static long backoffNanos(int attempts) {
        final int shift = Math.min(Math.max(attempts - 1, 0), 10);
        return Math.min(RETRY_BASE_NANOS << shift, RETRY_MAX_NANOS);
    }

    private static boolean due(PendingRequest pending, long nowNanos) {
        return nowNanos - pending.sentAtNanos >= pending.timeoutNanos;
    }

    /**
     * Sends a Minecraft packet to request the full stops data from the specified vehicle.
     * Re-sent with backoff while the server has not answered.
     * @param vehicleId The numeric id of the vehicle
     * @param sidingId The numeric siding id of the belonging vehicle
     */
    public static void requestVehicleStopsData(long vehicleId, long sidingId) {
        if(vehicleStopsCache.containsKey(vehicleId)) return; /* answered already */

        final long now = System.nanoTime();
        PendingRequest pending = pendingStopsRequests.get(vehicleId);
        if(pending == null) {
            pending = new PendingRequest();
            pendingStopsRequests.put(vehicleId, pending);
        } else if(pending.sidingId == sidingId && !due(pending, now)) {
            return; /* the same question is already in flight */
        }

        final boolean retry = pending.attempts > 0;
        pending.sidingId = sidingId;
        pending.sentAtNanos = now;
        pending.attempts++;
        pending.timeoutNanos = backoffNanos(pending.attempts);

        /* One visible line per vehicle (the first retry) so latest.log shows why
           a script is still on the limited stop list; later retries only in
           debug mode. */
        if(retry && (pending.attempts == 2 || JCMClientConfig.INSTANCE.debugMode.value())) {
            MTRScriptingModClient.LOGGER.warn("[MTR Scripting via JCM] Full stop data for vehicle {} (siding {}) was not answered by the server — retrying (attempt {}, next retry in {} ms). Scripts keep the client-assembled limited stop list until the server answers.",
                    vehicleId, sidingId, pending.attempts, pending.timeoutNanos / 1_000_000L);
        }
        Networking.sendPacketToServer(new RequestStopsDataC2SPacket(vehicleId, sidingId));
    }

    /**
     * Second round of data fetching (station / siding / route / platform
     * details for a vehicle's stops), with the same per-vehicle backoff so a
     * dropped answer cannot leave the stop list without names forever.
     */
    public static void requestMTRData(long vehicleId, List<Long> stationIds, List<Long> sidingIds, List<Long> routeIds, List<Long> platformIds) {
        if(stationIds.size() + sidingIds.size() + routeIds.size() + platformIds.size() == 0) return;

        final long now = System.nanoTime();
        PendingRequest pending = pendingDetailsRequests.get(vehicleId);
        if(pending != null && !due(pending, now)) return;
        if(pending == null) {
            pending = new PendingRequest();
            pendingDetailsRequests.put(vehicleId, pending);
        }
        pending.sentAtNanos = now;
        pending.attempts++;
        pending.timeoutNanos = backoffNanos(pending.attempts);
        Networking.sendPacketToServer(new RequestMTRDataC2SPacket(stationIds, sidingIds, routeIds, platformIds));
    }

    private static void requestMissingDetails(long vehicleId, BuiltStops built) {
        if(built.detailsComplete) return;
        if(built.missingStationIds.isEmpty() && built.missingSidingIds.isEmpty()
                && built.missingRouteIds.isEmpty() && built.missingPlatformIds.isEmpty()) {
            built.detailsComplete = true;
            return;
        }
        requestMTRData(vehicleId, built.missingStationIds, built.missingSidingIds,
                built.missingRouteIds, built.missingPlatformIds);
    }

    public static VehicleWrapper.StopsData buildVehicleStopsData(VehicleExtension vehicleExtension) {
        SimplifiedStopsData simplifiedStopsData = vehicleStopsCache.get(vehicleExtension.getId());
        if(simplifiedStopsData == null) return null;

        final long revision = mtrData.getRevision();
        BuiltStops cached = builtStopsCache.get(vehicleExtension.getId());
        if(cached != null && cached.data != null && cached.source == simplifiedStopsData
                && cached.sourceRevision == revision) {
            /* Cached graph is still current. Refresh only the siding reference:
            MTR swaps the object in sidingIdMap on sync, and the wrapper reads
            name/manual time from it. */
            cached.data.siding = VehicleDataCache.mtrData.sidingIdMap.get(
                    vehicleExtension.vehicleExtraData.getSidingId());
            /* Details the server has not delivered yet: keep asking (throttled). */
            if(!cached.detailsComplete) requestMissingDetails(vehicleExtension.getId(), cached);
            return cached.data;
        }

        Siding siding = VehicleDataCache.mtrData.sidingIdMap.get(vehicleExtension.vehicleExtraData.getSidingId());
        VehicleWrapper.StopsData stopsData = new VehicleWrapper.StopsData(siding, true);

        if(cached == null) {
            cached = new BuiltStops();
            builtStopsCache.put(vehicleExtension.getId(), cached);
        }
        cached.detailsComplete = siding != null;
        cached.missingStationIds.clear();
        cached.missingSidingIds.clear();
        cached.missingRouteIds.clear();
        cached.missingPlatformIds.clear();
        /* A siding id of 0 means "not synced yet" and is never fetchable; it is
           not worth a request (the stops request re-sends when the id arrives). */
        if(siding == null && vehicleExtension.vehicleExtraData.getSidingId() != 0) {
            cached.missingSidingIds.add(vehicleExtension.vehicleExtraData.getSidingId());
            cached.detailsComplete = false;
        }

        long lastPlatformId = 0;
        int stopIdx = 0;
        for(RouteStopsData routeStopsData : simplifiedStopsData.routeStopsData) {
            if(routeStopsData.stops.isEmpty()) continue;
            long routeId = routeStopsData.routeId;
            SimplifiedRoute route = VehicleDataCache.mtrData.routeIdMap.get(routeId);
            stopsData.routeToRun.add(routeId);
            if(route == null && !cached.missingRouteIds.contains(routeId)) {
                cached.missingRouteIds.add(routeId);
                cached.detailsComplete = false;
            }

            Station destinationStation = VehicleDataCache.mtrData.stationIdMap.get(routeStopsData.stops.get(routeStopsData.stops.size()-1).stationId);

            List<SimplifiedRoutePlatform> platforms = route == null ? java.util.Collections.emptyList() : route.getPlatforms();
            long[] platformIds = new long[platforms.size()];
            for(int i = 0; i < platforms.size(); i++) platformIds[i] = platforms.get(i).getPlatformId();
            RoutePlatformMatcher platformMatcher = new RoutePlatformMatcher(platformIds);
            List<VehicleWrapper.Stop> routeStops = new ArrayList<>();
            for(SimplifiedStop simplifiedStop : routeStopsData.stops) {
                Station station = VehicleDataCache.mtrData.stationIdMap.get(simplifiedStop.stationId);
                Platform platform = VehicleDataCache.mtrData.platformIdMap.get(simplifiedStop.platformId);
                if(station == null && simplifiedStop.stationId != 0 && !cached.missingStationIds.contains(simplifiedStop.stationId)) {
                    cached.missingStationIds.add(simplifiedStop.stationId);
                    cached.detailsComplete = false;
                }
                if(platform == null && simplifiedStop.platformId != 0 && !cached.missingPlatformIds.contains(simplifiedStop.platformId)) {
                    cached.missingPlatformIds.add(simplifiedStop.platformId);
                    cached.detailsComplete = false;
                }
                VehicleWrapper.Stop thisStop = new VehicleWrapper.Stop(route, station, platform, station == null ? platform == null ? "" : platform.getName() : station.getName(), simplifiedStop.destination, simplifiedStop.customDestination, simplifiedStop.distance, simplifiedStop.turnbackPlatform);
                thisStop.destinationStation = destinationStation;

                if(route != null) {
                    int routePlatformIndex = platformMatcher.match(simplifiedStop.platformId);
                    if(routePlatformIndex >= 0) {
                        SimplifiedRoutePlatform simplifiedRoutePlatform = platforms.get(routePlatformIndex);
                        final InterchangeRouteModes interchangeModes = new InterchangeRouteModes();
                        mtrData.stationInterchangeMap.getOrDefault(simplifiedStop.stationId, java.util.Collections.emptyList())
                                .forEach(e -> interchangeModes.add(e.color, e.name, e.getTransportMode(),
                                        e.getTransportType(), e.getRouteId()));
                        simplifiedRoutePlatform.forEach((color, name) -> {
                            name.forEach(routeName -> {
                                final InterchangeRouteModes.Entry entry = interchangeModes.getEntry(color, routeName);
                                thisStop.routeInterchanges.add(new VehicleWrapper.Stop.RouteInterchange(
                                        entry == null ? 0 : entry.routeId, color, routeName,
                                        entry == null ? null : entry.mode, entry == null ? null : entry.typeId()));
                            });
                        });
                    }
                }
                if(station != null) {
                    thisStop.connectingInterchanges.putAll(mtrData.connectingStationInterchangeMap.getOrDefault(station.getId(), new HashMap<>()));
                }

                boolean shouldAppendStop = false;
                if(!stopsData.allStops.isEmpty() && lastPlatformId == simplifiedStop.platformId) {
                    VehicleWrapper.Stop prevStop = stopsData.allStops.get(stopsData.allStops.size()-1);
                    prevStop.roundUpRoute = thisStop;
                    prevStop.reverseAtPlatform = true;
                    prevStop.isRouteSwitchoverStop = true;
                } else {
                    stopsData.allStops.add(thisStop);
                    shouldAppendStop = true;
                }
                routeStops.add(thisStop);
                stopsData.stopIdxToRouteStops.put(stopIdx, routeStops);
                lastPlatformId = simplifiedStop.platformId;
                if(shouldAppendStop) stopIdx++;
            }
        }

        cached.data = stopsData;
        cached.source = simplifiedStopsData;
        cached.sourceRevision = revision;
        /* Kick the first detail request for whatever is still missing right
           away; the hot path above keeps asking with backoff until complete. */
        if(!cached.detailsComplete) requestMissingDetails(vehicleExtension.getId(), cached);
        return stopsData;
    }

    public static void clearData() {
        stopsDataByteCounter = 0;
        mtrDataByteCounter = 0;
        vehicleStopsCache.clear();
        builtStopsCache.clear();
        pendingStopsRequests.clear();
        pendingDetailsRequests.clear();
        VehicleWrapper.StopsData.clearLimitedCache();
        mtrData.stations.clear();
        mtrData.platforms.clear();
        mtrData.routes.clear();
        mtrData.sidings.clear();
        mtrData.stationIdMap.clear();
        mtrData.platformIdMap.clear();
        mtrData.routeIdMap.clear();
        mtrData.sidingIdMap.clear();
        mtrData.stationInterchangeMap.clear();
        mtrData.connectingStationInterchangeMap.clear();
    }

    public static void putStopsDataCache(long vehicleId, SimplifiedStopsData stopsData) {
        vehicleStopsCache.put(vehicleId, stopsData);
        pendingStopsRequests.remove(vehicleId);
        /* The stop list changed: the detail request is re-evaluated from the
           freshly built graph (which may need different station ids). */
        pendingDetailsRequests.remove(vehicleId);
    }

    public static void clearStopsDataCache(long vehicleId) {
        vehicleStopsCache.remove(vehicleId);
        builtStopsCache.remove(vehicleId);
        pendingStopsRequests.remove(vehicleId);
        pendingDetailsRequests.remove(vehicleId);
    }

    public static void putMTRDataCache(MTRDatasetHolder other) {
        mtrData.addFrom(other);
    }

    public static void tick() {
        boolean needRegenerateCache = false;
        for(int i = 0; i < mtrData.stations.size(); i++) {
            Station data = mtrData.stations.get(i);
            Station mtrData = MinecraftClientData.getInstance().stationIdMap.get(data.getId());
            if(mtrData != null && !mtrData.equals(data)) {
                VehicleDataCache.mtrData.stations.set(i, mtrData);
                needRegenerateCache = true;
            }
        }
        for(int i = 0; i < mtrData.routes.size(); i++) {
            SimplifiedRoute data = mtrData.routes.get(i);
            SimplifiedRoute mtrData = MinecraftClientData.getInstance().simplifiedRouteIdMap.get(data.getId());
            if(mtrData != null && !mtrData.equals(data)) {
                VehicleDataCache.mtrData.routes.set(i, mtrData);
                needRegenerateCache = true;
            }
        }
        for(int i = 0; i < mtrData.platforms.size(); i++) {
            Platform data = mtrData.platforms.get(i);
            Platform mtrData = MinecraftClientData.getInstance().platformIdMap.get(data.getId());
            if(mtrData != null && !mtrData.equals(data)) {
                VehicleDataCache.mtrData.platforms.set(i, mtrData);
                needRegenerateCache = true;
            }
        }
        for(int i = 0; i < mtrData.sidings.size(); i++) {
            Siding data = mtrData.sidings.get(i);
            Siding mtrData = MinecraftClientData.getInstance().sidingIdMap.get(data.getId());
            if(mtrData != null && !mtrData.equals(data)) {
                VehicleDataCache.mtrData.sidings.set(i, mtrData);
                needRegenerateCache = true;
            }
        }
        if(needRegenerateCache) {
            /* generateIdMapCache bumps the dataset revision, which invalidates
            every builtStopsCache entry on the next build call. */
            mtrData.generateIdMapCache();
        }
    }

    public static class SimplifiedStopsData {
        public final List<RouteStopsData> routeStopsData = new ArrayList<>();

        public void addRouteStopsData(RouteStopsData routeStopsData) {
            this.routeStopsData.add(routeStopsData);
        }

        @Override
        public String toString() {
            return String.format("SimplifiedStopsData[routeStopsData=\n%s\n]", routeStopsData.stream().map(RouteStopsData::toString).collect(Collectors.joining("\n")));
        }
    }

    public static class RouteStopsData {
        public final long routeId;
        public final List<SimplifiedStop> stops;

        public RouteStopsData(long routeId) {
            this.routeId = routeId;
            this.stops = new ArrayList<>();
        }

        public void addStop(SimplifiedStop stop) {
            this.stops.add(stop);
        }

        @Override
        public String toString() {
            return String.format("RouteStopsData[routeId=%d, stopsData=\n%s\n]", routeId, stops.stream().map(SimplifiedStop::toString).collect(Collectors.joining("\n")));
        }
    }

    public static class SimplifiedStop {
        public final long stationId;
        public final long platformId;
        public final double distance;
        public final String destination;
        public final String customDestination;
        public final boolean turnbackPlatform;

        public SimplifiedStop(String destination, String customDestination, long stationId, long platformId, double distance, boolean turnbackPlatform) {
            this.stationId = stationId;
            this.platformId = platformId;
            this.distance = distance;
            this.destination = destination;
            this.customDestination = customDestination;
            this.turnbackPlatform = turnbackPlatform;
        }

        @Override
        public String toString() {
            return String.format("SimplifiedStop[stationId=%d,platformId=%d,distance=%f,destination=%s,turnbackPlatform=%s]", stationId, platformId, distance, destination, turnbackPlatform);
        }
    }
}
