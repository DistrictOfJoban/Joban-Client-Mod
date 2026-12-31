package com.lx862.jcm.mod.data.pids.preset;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
import java.util.Locale;

public class ScriptPIDSPreset extends PIDSPresetBase {
    private static final Identifier DEFAULT_THUMBNAIL = Constants.id("textures/gui/pids_preview_js.png");
    public final ParsedScript parsedScripts;

    private ScriptPIDSPreset(String id, @Nullable String name, Identifier thumbnail, List<String> blacklist, boolean outOfBound, boolean builtin, ParsedScript parsedScripts) {
        super(id, name, thumbnail, blacklist, outOfBound, builtin);
        this.parsedScripts = parsedScripts;
    }

    /**
     * Yanyang: a PIDS preset entry may freely mix JavaScript and C++.
     *
     * <p>{@code scriptLocations} (the 2.3.0-beta.2 key) classifies every entry
     * by itself — {@code *.js} is JavaScript, anything else is a C++ module
     * (platform-agnostic stem, full library path, or per-platform map). The
     * legacy {@code scriptFiles} key keeps its JS semantics (extensionless
     * entries are JS) but also accepts unambiguous native forms. Explicit
     * {@code "language"} values are honored as overrides: {@code "cpp"} keeps
     * the old native-only entry semantics, {@code "javascript"/"js"} forces
     * every location down the JS path. {@code nativeLibrary}/
     * {@code nativeLibraries} may be combined with .js entries.
     */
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

        final boolean explicitCpp = com.lx862.mtrscripting.mod.resource.ScriptResourceProvider.isNativeCppScript(rootJsonObject);
        final boolean explicitJs = !explicitCpp && com.lx862.mtrscripting.mod.resource.ScriptResourceProvider.isExplicitJavascript(rootJsonObject);

        final List<ScriptContent> scripts = new ObjectArrayList<>();
        final double scriptRateLimit = rootJsonObject.has("scriptRateLimit") ? rootJsonObject.get("scriptRateLimit").getAsDouble() : 0;
        final List<JsonElement> nativeDeclarations = new ArrayList<>();
        final List<ScriptContent> jsFiles = new ObjectArrayList<>();

        final JsonElement inputElement = (rootJsonObject.has("scriptInput") && !rootJsonObject.get("scriptInput").isJsonNull())
                ? rootJsonObject.get("scriptInput") : null;

        /* Legacy scriptFiles key: extensionless entries stay JavaScript,
           .so/.dll/.dylib paths and per-platform objects are native. */
        if(rootJsonObject.has("scriptFiles") && !rootJsonObject.get("scriptFiles").isJsonNull()) {
            JsonArray scriptFilesArray = rootJsonObject.get("scriptFiles").getAsJsonArray();
            for(int i = 0; i < scriptFilesArray.size(); i++) {
                collectScriptLocationEntry(scriptFilesArray.get(i), false, explicitJs, explicitCpp, id, jsFiles, nativeDeclarations);
            }
        }

        /* 2.3.0-beta.2 scriptLocations key: same auto-detection as the
           vehicle/lift/eyecandy script entries — extensionless = native. */
        if(rootJsonObject.has("scriptLocations") && !rootJsonObject.get("scriptLocations").isJsonNull()) {
            JsonArray scriptLocationsArray = rootJsonObject.get("scriptLocations").getAsJsonArray();
            for(int i = 0; i < scriptLocationsArray.size(); i++) {
                collectScriptLocationEntry(scriptLocationsArray.get(i), true, explicitJs, explicitCpp, id, jsFiles, nativeDeclarations);
            }
        }

        /* scriptTexts — pure JS, ignored in native-only (language=cpp)
           entries exactly like the JS locations above. */
        final boolean hasTexts = !explicitCpp && rootJsonObject.has("scriptTexts") && !rootJsonObject.get("scriptTexts").isJsonNull();

        /* Assemble the JS part: SCRIPT_INPUT first, then the texts, then the
           files. The JS part only exists when there is actual JS code —
           input alone doesn't spin up an empty script, so a native-only
           preset stays native-only. */
        if(!jsFiles.isEmpty() || hasTexts) {
            if(inputElement != null) {
                Identifier scriptLocationSource = Constants.id("internal/pids/internal_script_input/" + id);
                scripts.add(new ScriptContent(scriptLocationSource, "const SCRIPT_INPUT = " + inputElement.toString() + ";"));
            }

            if(hasTexts) {
                JsonArray scriptTextArray = rootJsonObject.get("scriptTexts").getAsJsonArray();
                for(int i = 0; i < scriptTextArray.size(); i++) {
                    Identifier scriptLocationSource = Constants.id("internal/pids/internal_script_texts/" + id + "/line" + i);
                    scripts.add(new ScriptContent(scriptLocationSource, scriptTextArray.get(i).getAsString()));
                }
            }

            scripts.addAll(jsFiles);
        }

        /* Legacy native fields: nativeLibrary/nativeLibraries are always C++
           declarations and can be combined with .js scriptLocations entries. */
        com.lx862.mtrscripting.mod.resource.ScriptResourceProvider.collectLegacyNativeFields(rootJsonObject, false, nativeDeclarations);

        if(!nativeDeclarations.isEmpty()) {
            com.lx862.jcm.nativeapi.NativeScriptManager.configure(id, inputElement, null);
            com.lx862.jcm.nativeapi.NativeScriptManager.configureCompileOptions(id,
                    com.lx862.jcm.nativeapi.CppScriptCompiler.Options.fromJson(rootJsonObject));
            final JsonArray merged = new JsonArray();
            for(JsonElement declaration : nativeDeclarations) {
                merged.add(declaration);
            }
            com.lx862.jcm.nativeapi.NativeScriptManager.loadManyFromDeclaration(id, merged);
        }

        final String scriptLang = rootJsonObject.has("scriptLang") ? rootJsonObject.get("scriptLang").getAsString() : ScriptingLanguage.RHINO_JS;
        ParsedScript.Configuration scriptConfiguration = ParsedScript.Configuration.create(scripts, scriptLang, scriptRateLimit);
        ParsedScript script = null;
        if(!scripts.isEmpty()) {
            try {
                script = JCMScripting.getScriptManager().parseScript(id + " (pids)", "pids", scriptConfiguration, JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value());
            } catch (Throwable e) {
                /* Keep the preset registered even when its JS/class part fails:
                   returning null dropped it from PIDSManager (silent black
                   preset). Every render path already handles parsedScripts ==
                   null, and native modules of the same id still run. */
                logError("parsing PIDS script (" + id + ")", e);
                JCMLogger.error("[JCM] PIDS preset \"" + id + "\" script failed to parse; the preset stays registered without a script", e);
                script = null;
            }
        }
        if(script == null && nativeDeclarations.isEmpty() && scripts.isEmpty()) return null;
        return new ScriptPIDSPreset(id, name, thumbnail, blackList, outOfBound, builtin, script);
    }

    /** Classify one script location entry and dispatch it to the JS file
        list or the native declaration list (shared classification rules with
        the MTR script entries in ScriptResourceProvider). */
    private static void collectScriptLocationEntry(JsonElement entryElement, boolean mtr4LocationsKey,
            boolean explicitJs, boolean explicitCpp, String id,
            List<ScriptContent> jsFiles, List<JsonElement> nativeDeclarations) {
        if(!explicitJs && com.lx862.mtrscripting.mod.resource.ScriptResourceProvider.isNativeScriptLocationEntry(entryElement, mtr4LocationsKey)) {
            nativeDeclarations.add(entryElement);
            return;
        }
        if(explicitCpp) {
            JCMLogger.warn("Ignoring JavaScript location {} in native (language=cpp) PIDS preset \"{}\" — remove the language field to mix JS and C++.", entryElement, id);
            return;
        }
        if(!entryElement.isJsonPrimitive()) {
            JCMLogger.warn("Unsupported non-string script location {} in PIDS preset \"{}\"!", entryElement, id);
            return;
        }
        Identifier scriptLocationSource = new Identifier(entryElement.getAsString());

        if(entryElement.getAsString().toLowerCase(Locale.ROOT).endsWith(".class")) {
            byte[] classBytes = com.lx862.mtrscripting.mod.resource.ScriptResourceProvider.readClassBytes(scriptLocationSource);
            if(classBytes == null || classBytes.length == 0) {
                JCMLogger.warn("Compiled script class {}:{} is missing (or empty)!", scriptLocationSource.getNamespace(), scriptLocationSource.getPath());
                return;
            }
            jsFiles.add(ScriptContent.compiledClass(scriptLocationSource, classBytes));
            return;
        }

        String scriptText = ResourceManagerHelper.readResource(scriptLocationSource);
        if(scriptText.isEmpty()) {
            JCMLogger.warn("Script {}:{} is either missing, or the file content is empty!", scriptLocationSource.getNamespace(), scriptLocationSource.getPath());
            return;
        }

        jsFiles.add(new ScriptContent(scriptLocationSource, scriptText));
    }

    @Override
    public void update(PIDSDrawContext context) {
        /* Yanyang: mixed entries run the C++ modules first, then the JS part
           below — each side captures into its own replay managers, so their
           draw calls never collide. A failed or platform-skipped native part
           simply doesn't run; a failed JS part keeps the native side alive.
           Shadow passes skip the native drive — same contract as the JS-only
           path (replay managers keep the last frame's calls). */
        if(!OptimizedRenderer.renderingShadows()) {
            if (com.lx862.jcm.nativeapi.NativeScriptManager.isLoaded(getId())) {
                PIDSWrapper pidsWrapper = new PIDSWrapper(context.blockEntity(), context.targetPlatformIds(), context.arrivals(), context.width(), context.height());
                com.lx862.jcm.nativeapi.NativeContentDriver.pids(getId(), pidsWrapper, context.world(), context.transformation(), context.facing(), context.light());
            }
        }
        if (parsedScripts == null) {
            return;
        }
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

    public static void logError(String action, Throwable e) {
        if(JCMClientConfig.INSTANCE.scripting.scriptDebugMode.value()) {
            JCMLogger.error("[JCM] Error while " + action + "!", e);

            JCMScripting.getScriptManager().scriptErrorNotifier.queue(() -> {
                // The queue is flushed when the player is in a world, but the
                // player may still have left between queueing and flushing.
                final ClientPlayerEntity player = MinecraftClient.getInstance().getPlayerMapped();
                if (player != null) {
                    player.sendMessage(Text.cast(VanillaTextWrapper.literal("[JCM] Error while " + action + "!").withColor("RED").withHoverText(VanillaTextWrapper.literal(e.getMessage()).withColor("RED")).impl()), false);
                    player.sendMessage(Text.cast(TextHelper.setStyle(TextHelper.literal("See Console for details."), Style.getEmptyMapped().withColor(TextFormatting.RED))), false);
                }
            });
        } else {
            JCMLogger.error("[JCM] Error while " + action + ": " + e.getMessage());
            JCMLogger.error("(Enable debug mode to see more information)");
        }
    }
}
