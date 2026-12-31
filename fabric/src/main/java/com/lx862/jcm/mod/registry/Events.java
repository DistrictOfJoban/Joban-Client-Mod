package com.lx862.jcm.mod.registry;

import com.lx862.jcm.mod.JCMClient;
import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.jcm.mod.data.JCMServerStats;
import com.lx862.jcm.mod.extra.JCMPatchForMTR;
import com.lx862.mtrscripting.core.util.GlobalRegisterJS;
import com.lx862.mtrscripting.mod.gui.hud.MTRScriptDebugOverlay;
import com.lx862.jcm.mod.resource.JCMResourceManager;
import com.lx862.mtrscripting.mod.resource.MtrScriptingResourceManager;
import com.lx862.jcm.mod.scripting.JCMScripting;
import com.lx862.mtrscripting.mod.impl.mtr.MTRContentScripting;
import com.lx862.mtrscripting.core.util.model.ModelManagerJS;
import com.lx862.mtrscripting.mod.impl.mtr.server.DoorDirectionManager;
import com.lx862.mtrscripting.mod.impl.mtr.server.PSDServerBindings;
import com.lx862.mtrscripting.mod.impl.mtr.vehicle.ServerDoorDirections;
import com.lx862.mtrscripting.mod.impl.mtr.vehicle.VehicleDataCache;
import com.lx862.jcm.mod.util.TextUtil;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.TextHelper;

public class Events {
    public static void register() {
        // Start Tick Event for counting tick
        JCMRegistry.REGISTRY.eventRegistry.registerStartServerTick(JCMServerStats::incrementGameTick);

        /* Yanyang: server-side door-opening-direction memory (the migrated
           self-learning). First start with this version scans every
           route-served platform of the save once — unloaded chunks included —
           stores the sides per route under the mtr data root, marks the
           scan so later boots never rescan, re-scans incrementally when
           platform blocks change (batch-tool safe), and answers client
           queries from the stored data. */
        JCMRegistry.REGISTRY.eventRegistry.registerServerStarted(DoorDirectionManager::onServerStarted);
        JCMRegistry.REGISTRY.eventRegistry.registerServerStopping(DoorDirectionManager::onServerStopping);
        JCMRegistry.REGISTRY.eventRegistry.registerEndWorldTick(DoorDirectionManager::onWorldTick);

        /* Yanyang/PSD: server-side PSD script binding storage — loads per
           dimension on first use, batches changes per tick and saves at shutdown. */
        JCMRegistry.REGISTRY.eventRegistry.registerStartServerTick(PSDServerBindings::onServerTick);
        JCMRegistry.REGISTRY.eventRegistry.registerServerStopping(PSDServerBindings::onServerStopping);
    }

    public static void registerClient() {
        /* "No C++ compiler" notice: an ANTE-style screen after startup plus
           a chat line after joining a world. Text follows the game language,
           falling back to en_us when the mod has no such language. */
        com.lx862.jcm.mod.registry.SafeRegistration.run("C++ compiler notice hook", () ->
        com.lx862.jcm.nativeapi.CppCompilerNotice.configure(new com.lx862.jcm.nativeapi.CppCompilerNotice.Notifier() {
            @Override
            public boolean showStartupScreen(String title, String[] lines, String button) {
                /* Still loading, or already in a world (the chat hint covers
                   that case): do not steal the screen. */
                if (MinecraftClient.getInstance().getPlayerMapped() != null
                        && !com.lx862.jcm.nativeapi.CppScriptCompiler.bundledCompilerFailed()) return true;
                MinecraftClient.getInstance().openScreen(new Screen(
                        new com.lx862.mtrscripting.mod.gui.screen.NoCppCompilerScreen(title, lines, button)));
                return true;
            }

            @Override
            public boolean sendChat(String message) {
                final ClientPlayerEntity player = MinecraftClient.getInstance().getPlayerMapped();
                if (player == null) return false;
                player.sendMessage(Text.cast(TextHelper.setStyle(
                        TextUtil.literal("[JCM] " + message),
                        Style.getEmptyMapped().withColor(TextFormatting.YELLOW))), false);
                return true;
            }
        }));

        JCMRegistryClient.REGISTRY_CLIENT.eventRegistryClient.registerStartClientTick(() -> {
            JCMClient.getMcMetaManager().tick();
            JCMScripting.tick();
            MTRContentScripting.tick();
            VehicleDataCache.tick();
            JCMPatchForMTR.tick();
            com.lx862.jcm.mod.scripting.psd.PSDClientBindings.tick();
            /* ABI 16: block-script bindings reload per dimension. */
            com.lx862.jcm.mod.scripting.block.NativeBlockScriptBindings.tick();

            if(MinecraftClient.getInstance().getWorldMapped() == null) {
                VehicleDataCache.clearData();
                com.lx862.jcm.mod.scripting.psd.PSDWallScanner.reset();
                com.lx862.jcm.mod.scripting.psd.PSDRouteStopCache.reset();
                com.lx862.jcm.mod.scripting.psd.PSDWrapper.PSDStationWrapper.resetCache();
                com.lx862.jcm.mod.scripting.psd.PSDClientBindings.reset();
                com.lx862.jcm.mod.scripting.block.NativeBlockScriptBindings.reset();
                /* Yanyang: drop the cached server door-direction answers
                   while out of a world; a fresh join re-requests what the
                   render path actually needs. (The old client-side on-disk
                   learning is gone — the memory now lives on the server.) */
                ServerDoorDirections.reset();
            }
            /* Peripheral tick work last and each step isolated: a failure
               here must never skip the script instance upkeep above (review #8). */
            com.lx862.jcm.mod.registry.SafeRegistration.run("pending C++ script attachment", com.lx862.jcm.nativeapi.NativeScriptManager::flushPendingCppModules);
            com.lx862.jcm.mod.registry.SafeRegistration.run("C++ compiler notice", com.lx862.jcm.nativeapi.CppCompilerNotice::tick);
            com.lx862.jcm.mod.registry.SafeRegistration.run("C++ compiler lease heartbeat", com.lx862.jcm.nativeapi.CppScriptCompiler::tickHeartbeat);
        });

        JCMRegistryClient.REGISTRY_CLIENT.eventRegistryClient.registerClientJoin(() -> {
            /* On behalf of MTR Scripting */
            MTRContentScripting.getScriptManager().scriptErrorNotifier.flush();
            JCMScripting.getScriptManager().scriptErrorNotifier.flush();
            JCMPatchForMTR.clearClientCaches();
            com.lx862.jcm.mod.registry.SafeRegistration.run("C++ compiler notice join", com.lx862.jcm.nativeapi.CppCompilerNotice::onJoin);
        });

        JCMRegistryClient.REGISTRY_CLIENT.eventRegistryClient.registerEndClientTick(() -> {
            if(KeyBinds.SCRIPT_BROWSER.wasPressed()) {
                com.lx862.jcm.mod.gui.screen.ModrinthBrowserScreen.open();
            }
            if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value() && KeyBinds.SCRIPT_DEBUG_SOURCE_PREV.wasPressed()) {
                MTRScriptDebugOverlay.previousSource();
            }
            if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value() && KeyBinds.SCRIPT_DEBUG_SOURCE_NEXT.wasPressed()) {
                MTRScriptDebugOverlay.nextSource();
            }
            if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value() && KeyBinds.SCRIPT_DEBUG_RELOAD.wasPressed()) {
                boolean isShiftPressed = MinecraftClient.getInstance().getOptionsMapped().getKeySneakMapped().isPressed();
                boolean isCtrlPressed = MinecraftClient.getInstance().getOptionsMapped().getKeySprintMapped().isPressed();
                if(!isShiftPressed && !isCtrlPressed) return;
                boolean shouldReloadJCM = isShiftPressed;

                if(MinecraftClient.getInstance().getPlayerMapped() != null) {
                    MutableText prefix = TextUtil.literal("[JCM] ").formatted(TextFormatting.AQUA);

                    if(shouldReloadJCM) {
                        MinecraftClient.getInstance().getPlayerMapped().sendMessage(Text.cast(TextHelper.append(prefix, TextUtil.literal("Reloading all JCM PIDS Scripts...").formatted(TextFormatting.YELLOW))), false);
                    } else {
                        MinecraftClient.getInstance().getPlayerMapped().sendMessage(Text.cast(TextHelper.append(prefix, TextUtil.literal("Reloading all MTR Scripts...").formatted(TextFormatting.YELLOW))), false);
                    }
                }

                if(shouldReloadJCM) {
                    JCMScripting.reset();
                    JCMResourceManager.reload();
                } else {
                    /* Yanyang: reset the C++ runtime on this path too — the
                       same reasons onClientReloadResource() does it apply
                       here, only worse: without it this keybind re-parses
                       the JS scripts while every dlopen'd C++ module stays
                       running (an updated .so with the same script id is
                       silently ignored), and the native instance-id cache
                       keeps serving ids the bridge has long forgotten
                       (ERR_INSTANCE, permanently blank train LCDs) — the
                       user pressing this very key to "fix" a dead LCD
                       could never revive it. */
                    com.lx862.jcm.nativeapi.NativeScriptManager.reload();
                    MTRContentScripting.reset();
                    MtrScriptingResourceManager.reload();
                }
            }
        });

        JCMRegistryClient.REGISTRY_CLIENT.eventRegistryClient.registerGuiRendering(graphicsHolder -> {
            MTRScriptDebugOverlay.render(graphicsHolder);
        });
    }

    public static void onClientReloadResource() {
        com.lx862.jcm.mod.scripting.psd.PSDScriptRenderer.reset();
        /* Yanyang: reset the C++ script runtime BEFORE the JS side re-parses.
           Without this, F3+T kept every dlopen'd module running (an updated
           .so with the same script id was silently ignored — the declaration
           guard in loadManyFromDeclaration is idempotent), SKIPPED/INPUTS
           entries for removed packs leaked forever, and NativeHost kept
           model handles that ModelManagerJS.reset() below was about to
           close — a use-after-free on the render thread for every native
           draw call after the reload. reload() disposes the modules,
           clears the per-instance states, draw registries and driver
           memos, and drops the NativeHost model/texture references first. */
        com.lx862.jcm.nativeapi.NativeScriptManager.reload();
        JCMScripting.reset();
        MTRContentScripting.reset();
        ModelManagerJS.reset();
        GlobalRegisterJS.reset();
        MtrScriptingResourceManager.reload();
        JCMResourceManager.reload();
    }
}
