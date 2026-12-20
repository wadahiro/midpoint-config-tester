package com.github.wadahiro.midpoint.tester.internal;

import java.util.ArrayList;
import java.util.List;

/**
 * Whether a reset may keep midPoint's provisioning caches: the resources with their parsed schemas (the resource cache)
 * and the connector instances and types (the connector manager). The reset clears midPoint's caches, as the restored
 * rows may differ from what they hold; then every test parses the schemas of the resources and connectors it uses
 * again, and initializes their connector instances again. Those caches hold what the resource and connector rows
 * say: when the rows the reset restores are those the caches were built from, and no resource or connector row was
 * written since, they still match them ({@link #keepAtReset}).
 * <p>The rows are identified by a token ({@link #rows}): a new one at each write of a resource or connector row, so
 * two states with the same token have the same rows, whichever snapshot they are. A reset to an older snapshot keeps
 * the caches when the rows did not change in between (a state taken before the last snapshot is no reason to clear
 * them).
 */
final class ProvisioningCaches {

    /** The provisioning caches among those of midPoint's cache registry (4.4+), by their class's simple name. */
    private static final java.util.Set<String> PROVISIONING = java.util.Set.of("ResourceCache", "ConnectorManager");

    /** Identifies the resource and connector rows of the live database: replaced at each write of one of them. */
    private static volatile Object rows = new Object();
    /** Whether the caches match {@link #rows} (no write since they were last known to match a state). */
    private static volatile boolean inSync;
    /** Whether the reset in progress keeps the provisioning caches ({@link #resetStarts}). */
    private static volatile boolean keepAtReset;

    private ProvisioningCaches() {
    }

    /** A resource or connector row was written: another set of rows, and the next reset clears the caches. */
    static void changed() {
        rows = new Object();
        inSync = false;
    }

    /**
     * A snapshot of the live database is taken: the caches match it. The token of its resource and connector rows,
     * to be given to {@link #nowInLineWith} and {@link #resetStarts} for the state of the snapshot.
     */
    static Object snapshotTaken() {
        inSync = true;
        return rows;
    }

    /** The database is back to a state of the rows {@code stamp} (the end of a reset), caches matching it; null: not known. */
    static void nowInLineWith(Object stamp) {
        if (stamp == null) {
            rows = new Object();
            inSync = false;
        } else {
            rows = stamp;
            inSync = true;
        }
    }

    /** At the start of a reset to a state of the rows {@code stamp}: whether the caches still match them, so the reset keeps them. */
    static boolean resetStarts(Object stamp) {
        keepAtReset = stamp != null && stamp == rows && inSync;
        return keepAtReset;
    }

    /** Whether the reset in progress keeps the provisioning caches ({@link #resetStarts}). */
    static boolean keepAtReset() {
        return keepAtReset;
    }

    /**
     * Invalidates every cache of midPoint's cache registry but the provisioning ones: the caches are the registry's
     * list, which it has no accessor for ({@code caches} of {@code CacheRegistryImpl} 4.4 to 4.10, {@code listeners} of
     * {@code CacheInvalidationDispatcherImpl} 4.11). False when the list cannot be read or a cache not invalidated so
     * (another version of midPoint): the caller then invalidates them all.
     */
    static boolean invalidateAllButProvisioning(Object registry) {
        return invalidateAllButProvisioning(registry, "caches")
                || invalidateAllButProvisioning(registry, "listeners");
    }

    static boolean invalidateAllButProvisioning(Object registry, String listField) {
        if (registry == null) {
            return false;
        }
        try {
            java.lang.reflect.Field field = registry.getClass().getDeclaredField(listField);
            field.setAccessible(true);
            List<Object> caches;
            synchronized (registry) {
                caches = new ArrayList<>((List<?>) field.get(registry));
            }
            for (Object cache : caches) {
                if (isProvisioning(cache.getClass())) {
                    continue;
                }
                java.lang.reflect.Method invalidate = invalidate(cache.getClass());
                if (invalidate == null) {
                    return false;
                }
                invalidate.invoke(cache, null, null, null);
            }
            return true;
        } catch (ReflectiveOperationException | ClassCastException e) {
            return false;
        }
    }

    private static boolean isProvisioning(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (PROVISIONING.contains(c.getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    /** {@code invalidate(Class, String, CacheInvalidationContext)} of a cache. */
    private static java.lang.reflect.Method invalidate(Class<?> type) {
        for (java.lang.reflect.Method m : type.getMethods()) {
            if ("invalidate".equals(m.getName()) && m.getParameterCount() == 3
                    && m.getParameterTypes()[0] == Class.class && m.getParameterTypes()[1] == String.class) {
                return m;
            }
        }
        return null;
    }
}
