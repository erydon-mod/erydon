package com.oliver.erydon.compat.lithium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import java.util.Arrays;

/** Remember a definite missing callback for each concrete block class. */
public final class CollisionCallbackCache {
    private static final ClassValue<Entry> ENTRIES = new ClassValue<>() {
        @Override
        protected Entry computeValue(Class<?> type) {
            return new Entry();
        }
    };

    private CollisionCallbackCache() {}

    public static boolean lookup(Class<?> type, Class<?> stop, boolean fallback, String method,
                                 Class<?>[] parameters, Operation<Boolean> original) {
        // Lithium returns its fallback if an optional class cannot be resolved.
        // Only with a true fallback does false definitively mean the method was absent.
        if (!fallback || type == null || method == null || parameters == null) {
            return original.call(type, stop, fallback, method, parameters);
        }
        Entry entry = ENTRIES.get(type);
        Signature absent = entry.absent;
        if (absent != null && absent.matches(stop, method, parameters)) {
            return false;
        }
        boolean result = original.call(type, stop, fallback, method, parameters);
        if (!result && absent == null) {
            entry.absent = new Signature(stop, method, parameters.clone());
        }
        return result;
    }

    private static final class Entry {
        volatile Signature absent;
    }

    private record Signature(Class<?> stop, String method, Class<?>[] parameters) {
        boolean matches(Class<?> limit, String name, Class<?>[] types) {
            return stop == limit && method.equals(name) && Arrays.equals(parameters, types);
        }
    }
}
