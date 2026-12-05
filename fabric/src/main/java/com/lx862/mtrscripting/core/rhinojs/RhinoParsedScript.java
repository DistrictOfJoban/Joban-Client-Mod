package com.lx862.mtrscripting.core.rhinojs;

import com.lx862.mtrscripting.core.ScriptManager;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.primitive.ParsedScript;
import com.lx862.mtrscripting.core.primitive.ScriptContent;
import com.lx862.mtrscripting.core.primitive.ScriptInstance;
import com.lx862.mtrscripting.core.util.ScriptResourceUtil;
import com.lx862.mtrscripting.core.util.TimingJS;
import com.lx862.mtrscripting.lib.org.mozilla.javascript.*;
import com.lx862.mtrscripting.mod.MTRScriptingMod;
import org.mtr.mapping.holder.Identifier;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;

/**
 * Represent a script parsed and executed under the Rhino JS engine.
 */
@ApiInternal
public class RhinoParsedScript extends ParsedScript {
    private Scriptable scope;
    private final List<Function> createFunctions;
    private final List<Function> renderFunctions;
    private final List<Function> disposeFunctions;
    /* Yanyang: getDoorAnimation(ctx, state, vehicle, door) — the synchronous
       per-leaf door hook driven by door_animation_type (see invokeDoorAnimation). */
    private final List<Function> doorAnimationFunctions;
    /* Yanyang: the synchronous door hook has its OWN fail cooldown so a
       throwing getDoorAnimation never silences the same script's render()
       (and vice versa); both are written from the render thread / executor. */
    private volatile long doorLastFailedTime = -1;
    private static final long DOOR_RESET_TIME = 4000;
    /** Stateless delegation to the manager's shutter; Rhino consults it for
     *  every live object wrapper and never mutates it, so constructing one
     *  per execution was pure garbage on the script executors. */
    private final MTRRhinoClassShutter classShutter;

    private static final Map<String, Script> compiledScriptCache = new HashMap<>();

    public RhinoParsedScript(ScriptManager scriptManager, String displayName, String contextName, ParsedScript.Configuration configuration) {
        super(scriptManager, displayName, contextName, configuration);
        this.createFunctions = new ArrayList<>();
        this.renderFunctions = new ArrayList<>();
        this.disposeFunctions = new ArrayList<>();
        this.doorAnimationFunctions = new ArrayList<>();
        this.classShutter = new MTRRhinoClassShutter(scriptManager.getClassShutter());
    }

    @Override
    public RhinoParsedScript parse(boolean verboseLogging) {
        try {
            Context cx = enterTimedContext();
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setClassShutter(classShutter);
            scope = new ImporterTopLevel(cx);
            parseScriptContent("\"use strict\";", "Use Strict Statement");
            ScriptResourceUtil.beginParseScript(this);

            /* Init global variables */
            exposeClassInstance("Timing", timing);
            scriptManager.parseScriptEvent.invoke(e -> e.accept(contextName, this));

            for(ScriptContent scriptEntry : scriptContents) {
                final Identifier scriptLocation = scriptEntry.location();
                final String scriptContent = scriptEntry.content();

                ScriptResourceUtil.executeScript(this, scriptLocation, scriptContent);

                tryAndAddFunction("create", createFunctions);
                tryAndAddFunction("render", renderFunctions);
                tryAndAddFunction("dispose", disposeFunctions);
                tryAndAddFunction("getDoorAnimation", doorAnimationFunctions);

                if(verboseLogging) {
                    scriptManager.getLogger().info("[MTR Scripting via JCM] Loaded script: {}:{}", scriptLocation.getNamespace(), scriptLocation.getPath());
                }
            }
        } finally {
            ScriptResourceUtil.finishParseScript();
            Context.exit();
        }
        return this;
    }

    @Override
    public void parseScriptContent(String str, String source) {
        Context cx = Context.getCurrentContext();
        if(cx == null) throw new IllegalStateException("No rhino context currently available!");
        Script script = compiledScriptCache.containsKey(source) ? compiledScriptCache.get(source) : cx.compileString(str, source, 1, null);
        script.exec(cx, scope);
        compiledScriptCache.put(source, script);
    }

    @Override
    public Future<?> invokeCreateFunctions(ScriptInstance<?> instance, Runnable finishCallback) {
        return invokeJSFunctions(instance, createFunctions, () -> {
                instance.setCreateFunctionInvoked(true);
                if (finishCallback != null) finishCallback.run();
        },
                // Ensure create function is re-invoked after error.
                () -> instance.setCreateFunctionInvoked(false)
        );
    }

    @Override
    public void invokeRenderFunctions(ScriptInstance<?> instance, Runnable finishCallback) {
        if(instance.isDisposing() || instance.shouldInvalidate() || instance.scriptTask != null && !instance.scriptTask.isDone()) {
            return;
        }
        if(instance.isCreateFunctionInvoked()) {
            instance.scriptTask = invokeJSFunctions(instance, renderFunctions, finishCallback, null);
        } else {
            instance.scriptTask = invokeCreateFunctions(instance, finishCallback);
        }
    }

    @Override
    public void invokeDisposeFunctions(ScriptInstance<?> instance, Runnable finishCallback) {
        if (!instance.beginDisposal()) return;
        // Serialize cleanup behind create/render; never rate-limit disposal
        // or close resources while the worker is still using them.
        invokeJSFunctions(instance, disposeFunctions, finishCallback, null, true);
    }

    private Future<?> invokeJSFunctions(ScriptInstance<?> scriptInstance, List<Function> functions, Runnable finishExecutionCallback, Runnable errorCallback) {
        return invokeJSFunctions(scriptInstance, functions, finishExecutionCallback, errorCallback, false);
    }

    private Future<?> invokeJSFunctions(ScriptInstance<?> scriptInstance, List<Function> functions, Runnable finishExecutionCallback, Runnable errorCallback, boolean disposing) {
        if (!disposing && (scriptInstance.isDisposing() || duringFailCooldown())) return null;
        if (!disposing && TimingJS.globalElapsed() - scriptInstance.lastExecuteTime < rateLimit) return null;

        return scriptManager.submitScriptTask(executorService, () -> {
            if (!disposing && (duringFailCooldown() || Thread.currentThread().isInterrupted())) return;

            boolean succeeded = false;
            try {
                Context cx = enterTimedContext();
                cx.setLanguageVersion(Context.VERSION_ES6);
                cx.setClassShutter(classShutter);
                timing.prepareForScript(scriptInstance);
                scriptInstance.beginTrackExecuteTime();
                if (!disposing || scriptInstance.isCreateFunctionInvoked()) {
                    for(Function func : functions) {
                        func.call(cx, scope, scope, new Object[] {
                            scriptInstance.getContextObject(),
                            scriptInstance.getOrCreateStateObject(() -> cx.newObject(scope)),
                            scriptInstance.getWrapperObject()
                        });
                    }
                }
                succeeded = true;
            } catch (Throwable e) {
                // Catch Throwable, not just Exception: an Error (e.g.
                // StackOverflowError from runaway recursion) used to escape
                // this worker and kill the whole script task thread. Log it
                // as fatal and let the cooldown/failure handling below keep
                // the retry policy in charge.
                if (e instanceof Error) {
                    scriptManager.getLogger().fatal("[MTR Scripting via JCM {}] Fatal error executing JS Script {}!", MTRScriptingMod.VERSION, displayName, e);
                } else {
                    scriptManager.getLogger().error("[MTR Scripting via JCM {}] Error executing JS Script {}!", MTRScriptingMod.VERSION, displayName);
                    if(e instanceof RhinoException) {
                        RhinoException re = ((RhinoException)e);
                        scriptManager.getLogger().error(cleanRhinoExceptionMessage(re.getMessage()));
                        for(String ste : re.getScriptStackTrace().split("\n")) {
                            scriptManager.getLogger().error("{}", ste);
                        }
                    } else {
                        scriptManager.getLogger().error("", e);
                    }

                    if(likelyDueToUndefinedParam(e.getMessage())) {
                        scriptManager.getLogger().warn("[MTR Scripting via JCM {}] [WARN] One or more parameter is UNDEFINED, is your variable assigned?", MTRScriptingMod.VERSION);
                    }
                }

                Exception capturedException = new Exception(cleanRhinoExceptionMessage(e.getMessage()), e);
                capturedScriptException = capturedException;
                if(errorCallback != null) errorCallback.run();
                // Discard an incomplete frame without destroying resources
                // held by an already-created instance. It will retry render
                // with the same state after cooldown; closing its textures
                // here would make that state permanently unusable.
                scriptInstance.getContextObject().resetForNextRun();
                if (disposing || !scriptInstance.isCreateFunctionInvoked()) {
                    scriptInstance.getContextObject().dispose();
                }
            } finally {
                try {
                    // Any failure path (Throwable included) enters the fail
                    // cooldown: succeeded is only set at the end of the try
                    // block, so a thrown Error also lands here.
                    if (!succeeded) lastFailedTime = System.currentTimeMillis();
                    scriptInstance.endTrackExecuteTime();
                    Context.exit();
                } finally {
                    if (disposing) scriptInstance.getContextObject().dispose();
                }
            }

            if((succeeded || disposing) && finishExecutionCallback != null) {
                try {
                    finishExecutionCallback.run();
                } catch (Exception e) {
                    scriptManager.getLogger().fatal("[MTR Scripting via JCM] Internal error during finalization work after script execution, this is a bug!", e);
                }
            }
        });
    }

    private void tryAndAddFunction(String name, List<Function> listToAdd) {
        Object func = scope.get(name, scope);
        if(func != Scriptable.NOT_FOUND) {
            if(func instanceof Function) {
                listToAdd.add((Function)func);
            }
            scope.delete(name);
        }
    }

    /* ------------------------------------------------------------------ */
    /* Yanyang: script-driven door animation (door_animation_type)         */
    /* ------------------------------------------------------------------ */

    @Override
    public boolean hasDoorAnimation() {
        return !doorAnimationFunctions.isEmpty();
    }

    /**
     * Runs create() on the calling thread when needed. The async path
     * (invokeCreateFunctions) submits to the script executor; the door hook
     * is queried on the render thread and must see an initialised state, so
     * the door instance's create() is executed inline instead — same
     * try/Throwable/cooldown discipline as invokeJSFunctions, minus the
     * executor hop. Only ever used for the dedicated door instance, which
     * never has a render task in flight.
     */
    @Override
    public boolean ensureCreatedSync(ScriptInstance<?> instance) {
        if (instance.isDisposing()) return false;
        if (instance.isCreateFunctionInvoked()) return true;
        if (createFunctions.isEmpty()) {
            /* No create() at all: mark ready so the door hook can run with a
               lazily created state object, exactly like the async path. */
            instance.setCreateFunctionInvoked(true);
            return true;
        }
        if (duringFailCooldown()) return false;
        final boolean ok = invokeSync(instance, createFunctions, null) != null;
        if (ok) instance.setCreateFunctionInvoked(true);
        return ok;
    }

    @Override
    public Object invokeDoorAnimation(ScriptInstance<?> instance, Object door) {
        if (doorAnimationFunctions.isEmpty() || instance == null || door == null) return null;
        if (instance.isDisposing()) return null;
        final long failed = doorLastFailedTime;
        if (failed != -1 && System.currentTimeMillis() - failed <= DOOR_RESET_TIME) return null;
        return invokeSync(instance, doorAnimationFunctions, door, true);
    }

    /**
     * Runs the given functions on the calling thread with a fresh Rhino
     * Context. Returns the LAST function's return value, or null when the
     * call was skipped or threw (the failure also starts the fail cooldown,
     * so a throwing door hook is retried at most every 4 s instead of
     * spamming the log every frame).
     */
    private Object invokeSync(ScriptInstance<?> scriptInstance, List<Function> functions, Object extraArgument) {
        return invokeSync(scriptInstance, functions, extraArgument, false);
    }

    private Object invokeSync(ScriptInstance<?> scriptInstance, List<Function> functions, Object extraArgument, boolean doorHook) {
        Context cx = null;
        boolean succeeded = false;
        Object result = null;
        try {
            cx = enterTimedContext();
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setClassShutter(classShutter);
            timing.prepareForScript(scriptInstance);
            scriptInstance.beginTrackExecuteTime();
            /* `cx` is reassigned on entry, so the state-object supplier
               closes over an effectively-final alias of it. */
            final Context context = cx;
            for (Function func : functions) {
                result = func.call(context, scope, scope, extraArgument == null ? new Object[] {
                        scriptInstance.getContextObject(),
                        scriptInstance.getOrCreateStateObject(() -> context.newObject(scope)),
                        scriptInstance.getWrapperObject()
                } : new Object[] {
                        scriptInstance.getContextObject(),
                        scriptInstance.getOrCreateStateObject(() -> context.newObject(scope)),
                        scriptInstance.getWrapperObject(),
                        extraArgument
                });
            }
            succeeded = true;
        } catch (Throwable e) {
            if (e instanceof Error) {
                scriptManager.getLogger().fatal("[MTR Scripting via JCM {}] Fatal error executing JS Script {}!", MTRScriptingMod.VERSION, displayName, e);
            } else {
                scriptManager.getLogger().error("[MTR Scripting via JCM {}] Error executing JS Script {} (synchronous door/create hook)!", MTRScriptingMod.VERSION, displayName);
                if(e instanceof RhinoException) {
                    RhinoException re = ((RhinoException)e);
                    scriptManager.getLogger().error(cleanRhinoExceptionMessage(re.getMessage()));
                    for(String ste : re.getScriptStackTrace().split("\n")) {
                        scriptManager.getLogger().error("{}", ste);
                    }
                } else {
                    scriptManager.getLogger().error("", e);
                }
            }
            capturedScriptException = new Exception(cleanRhinoExceptionMessage(e.getMessage()), e);
            result = null;
            /* Discard an incomplete run; the instance keeps its resources. */
            scriptInstance.getContextObject().resetForNextRun();
        } finally {
            try {
                if (!succeeded) {
                    if (doorHook) doorLastFailedTime = System.currentTimeMillis();
                    else lastFailedTime = System.currentTimeMillis();
                }
                scriptInstance.endTrackExecuteTime();
            } finally {
                if (cx != null) Context.exit();
            }
        }
        return succeeded ? (result == null ? Scriptable.NOT_FOUND : result) : null;
    }

    /**
     * Enters a Rhino context AND arms the execution watchdog.
     *
     * <p>{@code MTRRhinoContextFactory.observeInstructionCount} aborts scripts
     * that run longer than 10s, but it reads {@code MTRRhinoContext.startTime},
     * which was only ever set in {@code doTopCall()} — and this class executes
     * scripts via {@code script.exec} / {@code Function.call} after a bare
     * {@code Context.enter()}, so {@code doTopCall} never ran, {@code startTime}
     * stayed {@code -1} and the watchdog could never fire. A {@code while(true){}}
     * at script top level therefore hung the reload thread (and permanently
     * killed one of the script-executor threads, since nothing interrupts
     * them). Marking the start time right after entry arms the watchdog for
     * every execution path; the timeout surfaces as a normal script error
     * (caught by {@code invokeJSFunctions}) instead of a permanent hang.</p>
     */
    private static Context enterTimedContext() {
        final Context cx = Context.enter();
        if (cx instanceof MTRRhinoContext) {
            ((MTRRhinoContext) cx).startTime = System.currentTimeMillis();
        }
        return cx;
    }

    @Override
    public void exposeClassMethod(String name, Method method) {
        scope.put(name, scope, new NativeJavaMethod(method, name));
    }

    @Override
    public void exposeClass(String name, Class<?> cl) {
        scope.put(name, scope, new NativeJavaClass(scope, cl));
    }

    @Override
    public void exposeClassInstance(String name, Object classInstance) {
        scope.put(name, scope, new NativeJavaObject(scope, classInstance, com.lx862.mtrscripting.lib.org.mozilla.javascript.lc.type.TypeInfo.OBJECT));
    }

    public static void clearScriptCache() {
        compiledScriptCache.clear();
    }

    private static String cleanRhinoExceptionMessage(String s) {
        String errorMessage = s;
        if(likelyDueToUndefinedParam(s)) {
            errorMessage = errorMessage.replace("com.lx862.mtrscripting.lib.org.mozilla.javascript.Undefined", "UNDEFINED");
        }
        return errorMessage;
    }

    private static boolean likelyDueToUndefinedParam(String s) {
        return s != null && (s.startsWith("Can't find method") || s.startsWith("Java constructor for")) && s.contains("org.mozilla.javascript.Undefined");
    }
}
