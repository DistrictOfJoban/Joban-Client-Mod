package com.lx862.mtrscripting.mod.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.jcm.nativeapi.NativeScriptManager;
import com.lx862.mtrscripting.core.rhinojs.RhinoParsedScript;
import com.lx862.mtrscripting.core.util.ScriptResourceUtil;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.config.ante.ConfigResponderStorage;
import com.lx862.mtrscripting.mod.impl.mtr.MTRContentScripting;
import com.lx862.mtrscripting.mod.MTRScriptingModClient;
import com.lx862.mtrscripting.core.util.ConsoleJS;
import com.lx862.mtrscripting.mod.impl.mtr.eyecandy.config.ante.ConfigResponderStorage;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.ResourceManagerHelper;
import org.mtr.mapping.mapper.TextHelper;
import org.mtr.mod.Init;
import org.mtr.mod.client.CustomResourceLoader;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public class MtrScriptingResourceManager {
    public static final VehicleResourceProvider vehicle = new VehicleResourceProvider();
    public static final EyecandyResourceProvider eyecandy = new EyecandyResourceProvider();
    public static final LiftResourceProvider lift = new LiftResourceProvider();
    public static final PSDResourceProvider psd = new PSDResourceProvider();
    /* ABI 16: the three FangSu-anchored block-script kinds. */
    public static final BlockScriptResourceProvider blockScripts = new BlockScriptResourceProvider();

    public static void reload() {
        MTRScriptingModClient.LOGGER.info("[MTR Scripting via JCM] Loading MTR scripts...");

        /* Yanyang: route native-script hints (platform-skipped C++
           declarations) into the JCM debug mode interface — yellow
           chat line via scriptErrorNotifier, only when scripting
           debug mode is on. latest.log always gets them through
           JCMLogger inside NativeScriptManager. */
        NativeScriptManager.setDebugNotifier(message -> {
            if (!JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value()) return;
            MTRContentScripting.getScriptManager().scriptErrorNotifier.queue(() -> {
                final ClientPlayerEntity player = MinecraftClient.getInstance().getPlayerMapped();
                if (player != null) {
                    player.sendMessage(Text.cast(TextHelper.setStyle(
                            TextHelper.literal("[C++] " + message),
                            Style.getEmptyMapped().withColor(TextFormatting.YELLOW))), false);
                }
            });
        });

        vehicle.reset();
        eyecandy.reset();
        lift.reset();
        psd.reset();
        blockScripts.reset();
        /* Yanyang: drop the previous pack's door timings (client ramp + server sync). */
        com.lx862.jcm.mod.data.DoorAnimationTiming.clear();
        ScriptResourceUtil.resetCache();
        RhinoParsedScript.clearScriptCache();
        ConfigResponderStorage.reset();

        MTRContentScripting.getScriptManager().scriptErrorNotifier.reset();

        if(JCMClientConfig.INSTANCE.scripting.skipScriptParsing.value()) {
            MTRScriptingModClient.LOGGER.info("[MTR Scripting via JCM] Scripting has been disabled, not parsing any script.");
        } else {
            CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.beginReload();
            ConsoleJS consoleJS = new ConsoleJS();
            if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value()) {
                consoleJS.time("MTR Script Load Time");
            }
            vehicle.parseCustom();
            eyecandy.parseCustom();
            lift.parseCustom();
            parseCustomResources(false);
            parseCustomResources(true);
            if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value()) {
                consoleJS.timeEnd("MTR Script Load Time");
            }
            CustomResourceLoader.OPTIMIZED_RENDERER_WRAPPER.finishReload();
            /* Yanyang: one-line census of the C++ modules after discovery, so a
               "nothing renders" report can be triaged from the log. */
            com.lx862.jcm.nativeapi.NativeScriptManager.logCensus();
            /* Publish the pack's door_animation_time table (client ramp +
               server departure hold) and schedule the sync packet. */
            com.lx862.mtrscripting.mod.impl.mtr.vehicle.DoorAnimationHost.publishTimings();
        }

        if(MinecraftClient.getInstance().getPlayerMapped() != null) {
            MTRContentScripting.getScriptManager().scriptErrorNotifier.flush();
        }
    }

    private static void parseCustomResources(boolean pendingMigration) {
        String fileName = pendingMigration ? CustomResourceLoader.CUSTOM_RESOURCES_PENDING_MIGRATION_ID + ".json" : CustomResourceLoader.CUSTOM_RESOURCES_ID + ".json";

        ResourceManagerHelper.readAllResources(new Identifier(Init.MOD_ID, fileName), (inputStream) -> {
            try(InputStreamReader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8)) {
                final JsonObject rootObject = new JsonParser().parse(reader).getAsJsonObject();
                final boolean isLegacyResource = rootObject.has("custom_trains") || rootObject.has("custom_signs");

                vehicle.parseMtrResources(rootObject, isLegacyResource);
                eyecandy.parseMtrResources(rootObject, isLegacyResource);
                lift.parseMtrResources(rootObject, isLegacyResource);
                psd.parseMtrResources(rootObject, isLegacyResource);
                blockScripts.parseMtrResources(rootObject, isLegacyResource);
            } catch (Exception e) {
                ScriptResourceProvider.logError("parsing scripts in mtr_custom_resources.json", e);
            }
        });

        validateScriptEntries();
    }

    private static void validateScriptEntries() {
        vehicle.validate();
        eyecandy.validate();
        lift.validate();
        psd.validate();
        blockScripts.validate();
    }
}
