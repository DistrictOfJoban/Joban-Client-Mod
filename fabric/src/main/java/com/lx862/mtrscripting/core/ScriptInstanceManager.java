package com.lx862.mtrscripting.core;

import com.lx862.mtrscripting.core.primitive.ScriptInstance;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import com.lx862.mtrscripting.core.primitive.UniqueKey;
import com.lx862.mtrscripting.core.util.DataReaderJS;
import com.lx862.mtrscripting.core.util.ScriptResourceUtil;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Manages multiple instances of executing scripts
 */
@ApiInternal
public class ScriptInstanceManager {
    /* Yanyang: instances are CREATED on the render thread (vehicle / door
       drivers), retired on the client tick thread and wiped on reload from
       the main thread — a plain HashMap threw ConcurrentModificationException
       in tick() the moment a render-thread put() landed mid-iteration. */
    private final Map<UniqueKey, ScriptInstance> instances = new ConcurrentHashMap<>();
    private int elapsedTick = 0;

    public <T> ScriptInstance<T> getInstance(UniqueKey id, Supplier<ScriptInstance<T>> getInstance) {
        ScriptInstance<T> existingInstance = getInstance(id);
        if(existingInstance != null) {
            return existingInstance;
        }

        ScriptInstance<T> newInstance = getInstance.get();
        final ScriptInstance<T> raced = instances.putIfAbsent(id, newInstance);
        return raced == null ? newInstance : (ScriptInstance<T>) raced;
    }

    public <T> ScriptInstance<T> getInstance(UniqueKey id) {
        return instances.get(id);
    }

    public Map<UniqueKey, ScriptInstance> getInstances() {
        return new HashMap<>(this.instances);
    }

    public boolean isEmpty() {
        return instances.isEmpty();
    }



    public int tick() {
        elapsedTick++;
        int removedInstance = 0;
        /* ConcurrentHashMap: removal during iteration is legal, so the old
           full-map snapshot copy is gone entirely. */
        for(Map.Entry<UniqueKey, ScriptInstance> entry : instances.entrySet()) {
            if(entry.getValue().shouldInvalidate()) {
                ScriptInstance<?> instance = entry.getValue();
                removedInstance++;
                instances.remove(entry.getKey());
                // A create task may still be in flight. Cleanup must queue
                // behind it even before isCreateFunctionInvoked becomes true.
                instance.getScript().invokeDisposeFunctions(instance, null);
            }
        }

        if(elapsedTick % DataReaderJS.CACHE_TIMEOUT_TICK == 0) {
            ScriptResourceUtil.resetCache();
        }
        return removedInstance;
    }

    /**
     * Dispose and clear all script instance
     */
    public void reset() {
        for(ScriptInstance<?> instance : instances.values()) {
            instance.getScript().invokeDisposeFunctions(instance, null);
        }
        instances.clear();
    }
}
