package com.github.wadahiro.midpoint.tester.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The logins of the tester, reused. A login in the tester is no session: midPoint builds the user's principal (the user,
 * its authorizations from its roles, the security policy, in the newer lines the GUI profile) and puts it into Spring
 * Security's context, with no expiry; every actor's call does it for the actor and again for the administrator.
 *
 * <p>The principal is built from rows of the repository (and the clock), and which rows depends on the line and the
 * configuration, so nothing here lists them. Instead the whole repository has an <em>epoch</em>: a number that every
 * write (any object but a task or a node) replaces by a fresh one, before the write starts and after it ends. A login is
 * kept with the epoch it was built in, and put back only while the epoch and the clock are the same. A reset to a
 * snapshot brings the epoch the snapshot was taken in back, so a login built on that state is good again.
 *
 * <p>{@code -Dtester.loginCache=off} builds every login; {@code verify} builds every one and fails when it differs from
 * the one the cache would have put back (to find an input the epoch does not see).
 */
final class LoginCache {

    private enum Mode { OFF, ON, VERIFY }

    private static final Mode MODE = mode(System.getProperty("tester.loginCache", "on"));

    /** The types whose writes do not change what a principal is built from: the runtime state of tasks and nodes. */
    private static final Set<String> RUNTIME_TYPES = Set.of("TaskType", "NodeType");

    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static volatile long epoch = SEQUENCE.incrementAndGet();
    /** The epoch just after the database was restored, to tell whether anything was written since. */
    private static volatile long restoredAt = -1;
    /** The logins by user and epoch: of the epochs of the snapshots, and of the latest one for each user. */
    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();
    /** The epochs of the snapshots: a reset can bring any of them back. */
    private static final Set<Long> SNAPSHOT_EPOCHS = ConcurrentHashMap.newKeySet();

    private static final class Entry {
        final String user;
        final Authentication authentication;
        final long epoch;
        final Object clock;

        Entry(String user, Authentication authentication, long epoch, Object clock) {
            this.user = user;
            this.authentication = authentication;
            this.epoch = epoch;
            this.clock = clock;
        }
    }

    /** Builds the login of a user: puts the principal into Spring Security's context. */
    interface Builder {
        void login() throws Exception;
    }

    private LoginCache() {
    }

    private static Mode mode(String value) {
        switch (value.toLowerCase(java.util.Locale.ROOT)) {
            case "off":
                return Mode.OFF;
            case "verify":
                return Mode.VERIFY;
            default:
                return Mode.ON;
        }
    }

    /** False with {@code -Dtester.loginCache=off|verify}: the cache is not what runs. */
    static boolean caching() {
        return MODE == Mode.ON;
    }

    /** A write of an object of {@code type} (the simple name; null if unknown) starts or ended. */
    static void written(String type) {
        if (type == null || !RUNTIME_TYPES.contains(type)) {
            epoch = SEQUENCE.incrementAndGet();
        }
    }

    /** The epoch now: the state of the repository a snapshot is taken of (its logins are kept for a reset to it). */
    static long snapshotTaken() {
        long now = epoch;
        SNAPSHOT_EPOCHS.add(now);
        return now;
    }

    static long epoch() {
        return epoch;
    }

    /** The database was restored (from a snapshot or a dump): the repository is another one until told otherwise. */
    static void databaseRestored() {
        epoch = SEQUENCE.incrementAndGet();
        restoredAt = epoch;
    }

    /**
     * The restore ended, to the snapshot taken in {@code snapshotEpoch}: when nothing was written since it started, the
     * rows are the snapshot's and its epoch holds again.
     */
    static void restoredTo(long snapshotEpoch) {
        if (epoch == restoredAt) {
            epoch = snapshotEpoch;
        }
    }

    /**
     * Forgets every login (another database from a dump). The epochs of the snapshots stay: a snapshot taken before the
     * dump can still be reset to, and the logins built on it afterwards are kept as any snapshot's.
     */
    static void forget() {
        ENTRIES.clear();
        databaseRestored();
    }

    /**
     * Logs in {@code user}: puts the cached login back when one was built in this epoch and clock, else builds it with
     * {@code builder} and keeps it. True when the cached login was used.
     */
    static boolean login(String user, Object clock, Builder builder) throws Exception {
        if (MODE == Mode.OFF) {
            builder.login();
            return false;
        }
        long start = epoch;
        Entry entry = ENTRIES.get(user + '|' + start);
        boolean good = entry != null && Objects.equals(entry.clock, clock);
        if (good && MODE == Mode.ON) {
            SecurityContextHolder.getContext().setAuthentication(entry.authentication);
            return true;
        }
        builder.login();
        Authentication built = SecurityContextHolder.getContext().getAuthentication();
        if (good) {
            String cached = fingerprint(entry.authentication);
            String fresh = fingerprint(built);
            if (!cached.equals(fresh)) {
                throw new IllegalStateException("tester.loginCache=verify: the login of " + user + " built now differs"
                        + " from the one the cache would have used (epoch " + start + ", nothing written since):\n"
                        + "--- cached\n" + cached + "\n--- built\n" + fresh);
            }
        }
        // built while a write happened (or started): not kept
        if (built != null && epoch == start) {
            // the older ones of this user go, but those of a snapshot's epoch
            ENTRIES.values().removeIf(e -> e.user.equals(user) && !SNAPSHOT_EPOCHS.contains(e.epoch));
            ENTRIES.put(user + '|' + start, new Entry(user, built, start, clock));
        }
        return false;
    }

    /** What the clock says that a principal can depend on: the override and its offset (null: the real time). */
    static Object clockToken(Object clock) {
        return Collections.unmodifiableList(List.of(String.valueOf(field(clock, "override")),
                String.valueOf(field(clock, "overrideOffset"))));
    }

    private static Object field(Object target, String name) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "?";
        }
    }

    /** A text of the login that is the same for two logins that grant the same (identity hashes removed). */
    static String fingerprint(Authentication authentication) {
        if (authentication == null) {
            return "null";
        }
        Object principal = authentication.getPrincipal();
        StringBuilder text = new StringBuilder(String.valueOf(principal)).append('\n');
        List<String> authorities = new ArrayList<>();
        Collection<?> granted = authentication.getAuthorities();
        if (granted != null) {
            granted.forEach(a -> authorities.add(String.valueOf(a)));
        }
        Collections.sort(authorities);
        text.append(authorities).append('\n');
        // not the GUI profile: the GUI fills it in as pages use it (icons, default views), so a principal that was used
        // differs from a new one in that alone
        for (String getter : new String[] { "getFocus", "getUser", "getApplicableSecurityPolicy" }) {
            Object value = call(principal, getter);
            if (value != null) {
                text.append(getter).append(": ").append(dump(value)).append('\n');
            }
        }
        return text.toString().replaceAll("@[0-9a-f]{3,}", "@");
    }

    private static String dump(Object value) {
        Object dump = call(value, "debugDump");
        return String.valueOf(dump != null ? dump : value);
    }

    private static Object call(Object target, String method) {
        if (target == null) {
            return null;
        }
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
