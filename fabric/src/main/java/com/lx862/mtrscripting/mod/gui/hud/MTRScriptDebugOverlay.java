package com.lx862.mtrscripting.mod.gui.hud;

import com.google.common.base.Splitter;
import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.jcm.nativeapi.NativeScriptManager;
import com.lx862.jcm.mod.data.Pair;
import com.lx862.mtrscripting.mod.impl.mtr.vehicle.VehicleDataCache;
import com.lx862.mtrscripting.core.ScriptManager;
import com.lx862.mtrscripting.core.primitive.ScriptInstance;
import com.lx862.mtrscripting.core.primitive.UniqueKey;
import com.lx862.mtrscripting.core.util.GraphicsTexture;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mapping.mapper.GuiDrawing;
import org.mtr.mapping.mapper.SoundHelper;
import org.mtr.mapping.mapper.TextHelper;

import java.util.*;
import java.util.stream.Collectors;

public class MTRScriptDebugOverlay {
    private static final double IDEAL_FRAMERATE = 60;
    private static final int MAX_LIGHT = 0xF000F0;
    private static final int COLOR_RED = 0xFFFF8888;
    private static final int COLOR_BLUE = 0xFFCCCCFF;
    private static final int COLOR_YELLOW = 0xFFFFFF00;
    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final Identifier TAB_CHANGE_SOUND_ID = new Identifier("ui.button.click");
    private static final List<ScriptDebugSource> debugSources = new ArrayList<>();
    private static int sourceIndex;

    static { // Dummy source
        debugSources.add(ScriptDebugSource.EMPTY);
    }

    public static void registerDebugSource(String sourceName, ScriptManager scriptManager) {
        if(scriptManager == null) throw new IllegalArgumentException("scriptManager must not be null!");
        debugSources.add(new ScriptDebugSource(sourceName, scriptManager));
    }

    public static void render(GraphicsHolder graphicsHolder) {
        if(!JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value()) return;
        GuiDrawing guiDrawing = new GuiDrawing(graphicsHolder);

        graphicsHolder.translate(10, 10, 0);

        int textX = 0;
        MutableText sourceSelectText = TextHelper.literal("Showing scripts for: ").formatted(TextFormatting.GRAY);
        graphicsHolder.drawText(sourceSelectText, textX, 0, COLOR_WHITE, true, MAX_LIGHT);
        textX += GraphicsHolder.getTextWidth(sourceSelectText);

        for(int i = 0; i < debugSources.size(); i++) {
            boolean isSelected = i == sourceIndex;
            ScriptDebugSource source = debugSources.get(i);
            MutableText sourceText = TextHelper.literal("[" + source.getSourceName() + "]").formatted(isSelected ? TextFormatting.YELLOW : TextFormatting.GRAY);
            graphicsHolder.drawText(sourceText, textX, 0, COLOR_WHITE, true, MAX_LIGHT);
            textX += GraphicsHolder.getTextWidth(sourceText);
            textX += 5;
        }

        graphicsHolder.translate(10, 0, 0);

        ScriptDebugSource selectedSource = debugSources.get(sourceIndex);
        // Show network stats for debug
        if(selectedSource.sourceName.equals("MTR")) {
            graphicsHolder.translate(0, 10, 0);
            graphicsHolder.drawText(String.format("Stops data transferred: %.2f KB", VehicleDataCache.stopsDataByteCounter / 1024d), 0, 0, COLOR_YELLOW, true, MAX_LIGHT);
            graphicsHolder.translate(0, 10, 0);
            graphicsHolder.drawText(String.format("MTR data transferred: %.2f KB", VehicleDataCache.mtrDataByteCounter / 1024d), 0, 0, COLOR_YELLOW, true, MAX_LIGHT);
        }

        /* Yanyang: C++ native script modules — loaded (blue) and
           platform-skipped (red, with the reason). Shown whenever
           native declarations were seen this reload. */
        drawNativeScriptSection(graphicsHolder);

        if(selectedSource.scriptManager != null) {
            Map<String, List<Pair<UniqueKey, ScriptInstance>>> nameToInstances = getInstancesGroupedByName(selectedSource);

            graphicsHolder.translate(0, 10, 0);

            for(Map.Entry<String, List<Pair<UniqueKey, ScriptInstance>>> group : nameToInstances.entrySet()) {
                MutableText title = TextHelper.literal(group.getKey()).formatted(TextFormatting.UNDERLINE);
                graphicsHolder.drawText(title, 0, 0, COLOR_BLUE, true, MAX_LIGHT);

                graphicsHolder.translate(0, 12, 0);
                graphicsHolder.translate(10, 0, 0);
                int i = 0;

                for(Pair<UniqueKey, ScriptInstance> scriptInstancePair : group.getValue()) {
                    String keyName = scriptInstancePair.getLeft().toString();
                    ScriptInstance<?> scriptInstance = scriptInstancePair.getRight();

                    if(i >= 6) {
                        graphicsHolder.drawText(String.format("... and %d more script instance(s)", group.getValue().size() - i), 0, 0, COLOR_BLUE, true, MAX_LIGHT);
                        graphicsHolder.translate(0, 10, 0);
                        break;
                    }

                    double executionMs = scriptInstance.getLastExecutionDurationMs();

                    if(scriptInstance.getScript().duringFailCooldown()) {
                        Throwable ex = scriptInstance.getScript().getCapturedScriptException();
                        String exMessage = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                        graphicsHolder.drawText(String.format("%s FAILED", keyName), 0, 0, COLOR_RED, true, MAX_LIGHT);
                        /* Bare exceptions (e.g. a raw NullPointerException) carry a null message —
                           Splitter.split(null) would crash the HUD into a render loop. */
                        final Exception capturedException = scriptInstance.getScript().getCapturedScriptException();
                        final String exceptionText = capturedException == null || capturedException.getMessage() == null
                                ? String.valueOf(capturedException) : capturedException.getMessage();
                        for(String exLine : Splitter.fixedLength(60).split(exceptionText)) {
                            graphicsHolder.translate(0, 10, 0);
                            graphicsHolder.drawText(String.format(exLine), 5, 0, COLOR_RED, true, MAX_LIGHT);
                        }
                    } else if(scriptInstance.executionTimedOut(5000)) {
                        graphicsHolder.drawText(String.format("%s (Not Responding...)", keyName), 0, 0, 0x777777, true, MAX_LIGHT);
                    } else {
                        graphicsHolder.drawText(String.format("%s (%.2f ms)", keyName, executionMs), 0, 0, getExecTimeColor(executionMs), true, MAX_LIGHT);
                    }

                    graphicsHolder.translate(0, 10, 0);

                    graphicsHolder.translate(10, 0, 0);
                    drawScriptDebugInfo(graphicsHolder, guiDrawing, scriptInstance);
                    graphicsHolder.translate(-10, 0, 0);
                    i++;
                }
                graphicsHolder.translate(-10, 0, 0);
            }
        }
    }

    private static void drawNativeScriptSection(GraphicsHolder graphicsHolder) {
        final java.util.List<NativeScriptManager.NativeScriptModule> nativeModules = NativeScriptManager.getModules();
        final Map<String, String> skippedNatives = NativeScriptManager.getSkippedScripts();
        if(nativeModules.isEmpty() && skippedNatives.isEmpty()) return;

        graphicsHolder.translate(0, 12, 0);
        MutableText title = TextHelper.literal("C++ Native Scripts (" + NativeScriptManager.getPlatformKeyExact() + ")").formatted(TextFormatting.UNDERLINE);
        graphicsHolder.drawText(title, 0, 0, COLOR_BLUE, true, MAX_LIGHT);
        graphicsHolder.translate(0, 12, 0);
        graphicsHolder.translate(10, 0, 0);

        /* ABI 16 era perf panel: host crossings (Java upcalls from C++),
           snapshot marshal bytes and the native mtrRender time, as
           per-second rates sampled between HUD frames. The counters are
           cumulative; the deltas make them per-frame readable. */
        drawNativePerfPanel(graphicsHolder);

        for(NativeScriptManager.NativeScriptModule module : nativeModules) {
            graphicsHolder.drawText(String.format("%s (%s, ABI %d, %d B state, avg %.2f ms)",
                    module.getScriptId(), module.getScriptType(), module.getAbiVersion(), module.getStateSize(),
                    module.getAverageRenderMillis()), 0, 0, COLOR_BLUE, true, MAX_LIGHT);
            graphicsHolder.translate(0, 10, 0);
        }

        for(Map.Entry<String, String> skipped : skippedNatives.entrySet()) {
            graphicsHolder.drawText(String.format("%s SKIPPED", skipped.getKey()), 0, 0, COLOR_RED, true, MAX_LIGHT);
            graphicsHolder.translate(0, 10, 0);
            for(String line : Splitter.fixedLength(70).split(skipped.getValue())) {
                graphicsHolder.drawText(String.format("  %s", line), 0, 0, COLOR_RED, true, MAX_LIGHT);
                graphicsHolder.translate(0, 10, 0);
            }
        }

        graphicsHolder.translate(-10, 0, 0);
    }

    /* Delta-sampling state for the native perf panel. */
    private static long perfLastHostCalls, perfLastSnapshotBytes, perfLastRenderCalls, perfLastNativeMicros, perfLastSampleNanos;

    private static void drawNativePerfPanel(GraphicsHolder graphicsHolder) {
        final long now = System.nanoTime();
        final long hostCalls = com.lx862.jcm.nativeapi.NativePerfCounters.hostCalls();
        final long snapshotBytes = com.lx862.jcm.nativeapi.NativePerfCounters.snapshotBytes();
        final long renderCalls = com.lx862.jcm.nativeapi.NativePerfCounters.renderCalls();
        final long nativeMicros = com.lx862.jcm.nativeapi.NativePerfCounters.nativeMicros();
        final double seconds = Math.max(1e-6, (now - perfLastSampleNanos) / 1e9);
        final double hostPerSec = (hostCalls - perfLastHostCalls) / seconds;
        final double snapshotKiBPerSec = (snapshotBytes - perfLastSnapshotBytes) / 1024.0 / seconds;
        final double renderPerSec = (renderCalls - perfLastRenderCalls) / seconds;
        final double nativeMsPerSec = (nativeMicros - perfLastNativeMicros) / 1000.0 / 1000.0 / seconds;
        perfLastHostCalls = hostCalls;
        perfLastSnapshotBytes = snapshotBytes;
        perfLastRenderCalls = renderCalls;
        perfLastNativeMicros = nativeMicros;
        perfLastSampleNanos = now;

        graphicsHolder.drawText(String.format("native: %.2f ms/s | %d renders/s | host calls %.1f/s | snapshot %.2f KiB/s",
                nativeMsPerSec, Math.round(renderPerSec), hostPerSec, snapshotKiBPerSec), 0, 0, COLOR_YELLOW, true, MAX_LIGHT);
        graphicsHolder.translate(0, 10, 0);
    }

    private static int getScriptInstanceSortScore(ScriptInstance<?> scriptInstance) {
        if(scriptInstance instanceof SortableScriptInstance) {
            return ((SortableScriptInstance)scriptInstance).getSortScore();
        } else {
            return 0;
        }
    }

    private static Map<String, List<Pair<UniqueKey, ScriptInstance>>> getInstancesGroupedByName(ScriptDebugSource selectedSource) {
        Map<String, List<Pair<UniqueKey, ScriptInstance>>> groupedMap = new HashMap<>();
        if(debugSources.isEmpty()) return groupedMap;

        for(Map.Entry<UniqueKey, ScriptInstance> map : selectedSource.getScriptManager().getInstanceManager().getInstances().entrySet()) {
            List<Pair<UniqueKey, ScriptInstance>> existingInstances = groupedMap.getOrDefault(map.getValue().getScript().getDisplayName(), new ArrayList<>());
            if(!map.getValue().shouldInvalidate()) {
                existingInstances.add(new Pair<>(map.getKey(), map.getValue()));
            }
            groupedMap.put(map.getValue().getScript().getDisplayName(), existingInstances);
        }

        Object2IntOpenHashMap<String> groupSortScores = new Object2IntOpenHashMap<>();
        for(String group : groupedMap.keySet()) {
            // Sort instance by execution time
            int[] groupScore = {Integer.MAX_VALUE};
            List<Pair<UniqueKey, ScriptInstance>> instances = groupedMap.get(group);

            instances.forEach(e -> {
                int score = getScriptInstanceSortScore(e.getRight());
                groupScore[0] = Math.min(groupScore[0], score);
            });

            groupedMap.get(group).sort(Comparator.comparingInt(e -> getScriptInstanceSortScore(e.getRight())));
            groupSortScores.put(group, groupScore[0]);
        }

        Map<String, List<Pair<UniqueKey, ScriptInstance>>> sortedGroupedMap = new LinkedHashMap<>();
        for(Map.Entry<String, List<Pair<UniqueKey, ScriptInstance>>> entry : groupedMap
                .entrySet().stream()
                .sorted(Comparator.comparingInt(v -> groupSortScores.getInt(v.getKey())))
                .collect(Collectors.toList())
        ) {
            sortedGroupedMap.put(entry.getKey(), entry.getValue());
        }

        return sortedGroupedMap;
    }

    private static void drawScriptDebugInfo(GraphicsHolder graphicsHolder, GuiDrawing guiDrawing, ScriptInstance scriptInstance) {
        final int maxTexWidth = MinecraftClient.getInstance().getWindow().getScaledWidth() - 10 - 10 - 10;
        final int maxTexHeight = MinecraftClient.getInstance().getWindow().getScaledHeight() / 3;


        for(Map.Entry<String, Object> debugInfoEntry : new LinkedHashMap<>(scriptInstance.getContextObject().getDebugInfo()).entrySet()) {
            String key = debugInfoEntry.getKey();
            Object value = debugInfoEntry.getValue();

            graphicsHolder.drawText(String.format("%s: %s", key, value instanceof GraphicsTexture ? "" : value), 0, 0, COLOR_WHITE, true, MAX_LIGHT);
            graphicsHolder.translate(0, 10, 0);

            if(value instanceof GraphicsTexture) {
                GraphicsTexture texture = (GraphicsTexture) value;
                double scale = (double)maxTexWidth / texture.width;
                final int initialHeight = (int)(texture.height * scale);

                if(initialHeight >= maxTexHeight) {
                    scale *= (maxTexHeight / (double)initialHeight);
                }

                final int finalWidth = (int)(texture.width * scale);
                final int finalHeight = (int)(texture.height * scale);

                guiDrawing.beginDrawingTexture(texture.identifier);
                guiDrawing.drawTexture(0, 0, finalWidth, finalHeight, 0, 0, 1, 1);
                guiDrawing.finishDrawingTexture();

                graphicsHolder.translate(0, finalHeight, 0);
            }
        }
    }

    private static int getExecTimeColor(double executionMs) {
        if(executionMs > (1000/(IDEAL_FRAMERATE/2))) {
            return COLOR_RED;
        } else if(executionMs > (1000/IDEAL_FRAMERATE)) {
            return COLOR_YELLOW;
        } else {
            return COLOR_BLUE;
        }
    }

    public static void previousSource() {
        if(sourceIndex-1 >= 0) {
            sourceIndex--;
            ClientPlayerEntity player = MinecraftClient.getInstance().getPlayerMapped();
            if(player != null) player.playSound(SoundHelper.createSoundEvent(TAB_CHANGE_SOUND_ID), 1, 1);
        }
    }

    public static void nextSource() {
        if(sourceIndex+1 < debugSources.size()) {
            sourceIndex++;
            ClientPlayerEntity player = MinecraftClient.getInstance().getPlayerMapped();
            if(player != null) player.playSound(SoundHelper.createSoundEvent(TAB_CHANGE_SOUND_ID), 1, 1);
        }
    }

    public static class ScriptDebugSource {
        private final String sourceName;
        private final ScriptManager scriptManager;
        public static ScriptDebugSource EMPTY = new ScriptDebugSource("None", null);

        public ScriptDebugSource(String sourceName, ScriptManager scriptManager) {
            this.sourceName = sourceName;
            this.scriptManager = scriptManager;
        }

        public String getSourceName() {
            return sourceName;
        }

        public ScriptManager getScriptManager() {
            return scriptManager;
        }
    }
}
