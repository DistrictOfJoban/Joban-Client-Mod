package com.lx862.jcm.mod.data.pids.preset;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lx862.jcm.mod.Constants;
import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.jcm.mod.scripting.JCMScripting;
import com.lx862.jcm.mod.scripting.pids.PIDSScriptContext;
import com.lx862.jcm.mod.scripting.pids.PIDSScriptInstance;
import com.lx862.jcm.mod.scripting.pids.PIDSWrapper;
import com.lx862.jcm.mod.util.JCMLogger;
import com.lx862.mtrscripting.core.api.ScriptingLanguage;
import com.lx862.mtrscripting.core.integration.VanillaTextWrapper;
import com.lx862.mtrscripting.core.primitive.ParsedScript;
import com.lx862.mtrscripting.core.primitive.ScriptContent;
import com.lx862.mtrscripting.core.primitive.UniqueKey;
import com.lx862.mtrscripting.core.primitive.ScriptInstance;
import com.lx862.mtrscripting.core.util.ScriptVector3f;
import com.lx862.mtrscripting.mod.util.JsonUtil;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.OptimizedRenderer;
import org.mtr.mapping.mapper.ResourceManagerHelper;
import org.mtr.mapping.mapper.TextHelper;
import org.mtr.mod.render.StoredMatrixTransformations;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class ScriptPIDSPreset extends PIDSPresetBase {
    private static final Identifier DEFAULT_THUMBNAIL = Constants.id("textures/gui/pids_preview_js.png");
    public final ParsedScript parsedScripts;

    private ScriptPIDSPreset(String id, @Nullable String name, Identifier thumbnail, List<String> blacklist, boolean outOfBound, boolean builtin, ParsedScript parsedScripts) {
        super(id, name, thumbnail, blacklist, outOfBound, builtin);
        this.parsedScripts = parsedScripts;
    }

    public static ScriptPIDSPreset parse(JsonObject rootJsonObject) throws Exception {
        final String id = rootJsonObject.get("id").getAsString();
        final String name = rootJsonObject.has("name") ? rootJsonObject.get("name").getAsString() : null;
        final boolean builtin = JsonUtil.getBoolean("builtin", false, rootJsonObject);
        final boolean outOfBound = JsonUtil.getBoolean("outOfBound", false, rootJsonObject);
        final Identifier thumbnail = rootJsonObject.has("thumbnail") ? new Identifier(rootJsonObject.get("thumbnail").getAsString()) : DEFAULT_THUMBNAIL;
        List<String> blackList = new ArrayList<>();
        if(rootJsonObject.has("blacklist")) {
            JsonArray blacklistedPIDS = rootJsonObject.getAsJsonArray("blacklist");
            for(int i = 0; i < blacklistedPIDS.size(); i++) {
                blackList.add(blacklistedPIDS.get(i).getAsString());
            }
        }

        final List<ScriptContent> scripts = new ObjectArrayList<>();
        final double scriptRateLimit = rootJsonObject.has("scriptRateLimit") ? rootJsonObject.get("scriptRateLimit").getAsDouble() : 0;
        // Parse script input and pass to the script
        if(rootJsonObject.has("scriptInput")) {
            String str = rootJsonObject.get("scriptInput").toString();
            Identifier scriptLocationSource = Constants.id("internal/pids/internal_script_input/" + id);
            scripts.add(new ScriptContent(scriptLocationSource, "const SCRIPT_INPUT = " + str + ";"));
        }

        if(rootJsonObject.has("scriptTexts")) {
            JsonArray scriptTextArray = rootJsonObject.get("scriptTexts").getAsJsonArray();
            for(int i = 0; i < scriptTextArray.size(); i++) {
                Identifier scriptLocationSource = Constants.id("internal/pids/internal_script_texts/" + id + "/line" + i);
                String scriptText = scriptTextArray.get(i).getAsString();
                scripts.add(new ScriptContent(scriptLocationSource, scriptText));
            }
        }

        if(rootJsonObject.has("scriptFiles")) {
            JsonArray scriptFilesArray = rootJsonObject.get("scriptFiles").getAsJsonArray();
            for(int i = 0; i < scriptFilesArray.size(); i++) {
                Identifier scriptLocationSource = new Identifier(scriptFilesArray.get(i).getAsString());
                String scriptText = ResourceManagerHelper.readResource(scriptLocationSource);
                if(scriptText.isEmpty()) {
                    JCMLogger.warn("Script {}:{} is either missing, or the file content is empty!", scriptLocationSource.getNamespace(), scriptLocationSource.getPath());
                    continue;
                }

                scripts.add(new ScriptContent(scriptLocationSource, scriptText));
            }
        }

        final String scriptLang = rootJsonObject.has("scriptLang") ? rootJsonObject.get("scriptLang").getAsString() : ScriptingLanguage.RHINO_JS;
        ParsedScript.Configuration scriptConfiguration = ParsedScript.Configuration.create(scripts, scriptLang, scriptRateLimit);
        try {
            ParsedScript script = scripts.isEmpty() ? null : JCMScripting.getScriptManager().parseScript(id + " (pids)", "pids", scriptConfiguration, JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value());
            return script == null ? null : new ScriptPIDSPreset(id, name, thumbnail, blackList, outOfBound, builtin, script);
        } catch (Exception e) {
            logError("parsing PIDS script (" + id + ")", e);
            return null;
        }
    }

    @Override
    public void update(PIDSDrawContext context) {
        ScriptInstance<PIDSWrapper> scriptInstance = JCMScripting.getScriptManager().getInstanceManager().getInstance(new UniqueKey("pids", getId(), context.pos().getX(), context.pos().getY(), context.pos().getZ()), () -> new PIDSScriptInstance(context.blockEntity(), parsedScripts));

        if(scriptInstance instanceof PIDSScriptInstance) {
            PIDSScriptInstance pidsScriptInstance = (PIDSScriptInstance) scriptInstance;
            PIDSScriptContext scriptContext = (PIDSScriptContext)scriptInstance.getContextObject();

            if(!OptimizedRenderer.renderingShadows()) {
                PIDSWrapper pidsWrapper = new PIDSWrapper(context);
                scriptInstance.setWrapperObject(pidsWrapper);
                scriptInstance.getScript().invokeRenderFunctions(scriptInstance, () -> {
                    pidsScriptInstance.saveRenderCalls(scriptContext.getRenderManager());
                    pidsScriptInstance.saveSoundCalls(scriptContext.getSoundManager());
                    scriptContext.resetForNextRun();
                });
            }
        }
    }

    @Override
    public void draw(PIDSDrawContext context) {
        ScriptInstance<PIDSWrapper> scriptInstance = JCMScripting.getScriptManager().getInstanceManager().getInstance(new UniqueKey("pids", getId(), context.pos().getX(), context.pos().getY(), context.pos().getZ()), () -> new PIDSScriptInstance(context.blockEntity(), parsedScripts));
        StoredMatrixTransformations transform = context.transformation().copy();

        if(scriptInstance instanceof PIDSScriptInstance) {
            context.graphicsHolder().translate(0, 0, -0.005);
            PIDSScriptInstance pidsScriptInstance = (PIDSScriptInstance) scriptInstance;
            pidsScriptInstance.getRenderManager().invoke(context.world(), transform, context.facing(), context.light());
            pidsScriptInstance.getSoundManager().invoke(context.world(), new ScriptVector3f(context.pos()));
        }
    }

    @Override
    public int getTextColor() {
        return 0;
    }

    @Override
    public boolean isRowHidden(int row) {
        return false;
    }

    public static void logError(String action, Exception e) {
        if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value()) {
            JCMLogger.error("[JCM] Error while " + action + "!", e);

            JCMScripting.getScriptManager().scriptErrorNotifier.queue(() -> {
                MinecraftClient.getInstance().getPlayerMapped().sendMessage(Text.cast(VanillaTextWrapper.literal("[JCM] Error while " + action + "!").withColor("RED").withHoverText(VanillaTextWrapper.literal(e.getMessage()).withColor("RED")).impl()), false);
                MinecraftClient.getInstance().getPlayerMapped().sendMessage(Text.cast(TextHelper.setStyle(TextHelper.literal("See Console for details."), Style.getEmptyMapped().withColor(TextFormatting.RED))), false);
            });
        } else {
            JCMLogger.error("[JCM] Error while " + action + ": " + e.getMessage());
            JCMLogger.error("(Enable debug mode to see more information)");
        }
    }
}
