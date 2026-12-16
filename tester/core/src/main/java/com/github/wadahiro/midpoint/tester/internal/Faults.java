package com.github.wadahiro.midpoint.tester.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.evolveum.midpoint.prism.delta.ItemDelta;

/**
 * The faults a test injected: writes midPoint makes to its repository that fail on demand, for the objects of a type
 * (and a name, and an item) the test names. {@link EffectsHook}'s repository proxy asks {@link #check} before each
 * write, so the code under test (a script, a task, a mapping) runs as it is and meets the failure where midPoint's
 * model writes. A fault lasts until the test ends ({@link #clearIfStarted}) and is part of a checkpoint.
 */
public final class Faults {

    /** A write that fails: of the objects of the type whose name matches (null: any), of the item (null: any). */
    public static final class Rule {
        final Class<?> type;
        final String name;
        final String itemPath;
        final RuntimeException failure;
        final AtomicInteger fired = new AtomicInteger();

        public Rule(Class<?> type, String name, String itemPath, RuntimeException failure) {
            this.type = type;
            this.name = name;
            this.itemPath = itemPath;
            this.failure = failure;
        }

        /** How many writes it made fail. */
        public int fired() {
            return fired.get();
        }

        /** Takes the fault away; the count stays. */
        public void remove() {
            Writes.count();
            RULES.remove(this);
        }

        boolean matchesType(Class<?> written) {
            return written != null && type.isAssignableFrom(written);
        }

        boolean matchesName(String written) {
            return name == null || name.equals(written);
        }

        /** An item is checked on the modifications only; a write of another kind (add, delete) does not match it. */
        boolean matchesItem(boolean modification, Collection<?> deltas) {
            if (itemPath == null) {
                return true;
            }
            if (!modification || deltas == null) {
                return false;
            }
            for (Object delta : deltas) {
                if (delta instanceof ItemDelta) {
                    String changed = EffectsCapture.pathText(((ItemDelta<?, ?>) delta).getPath(), false);
                    // the item itself, something inside it, or the container that holds it replaced as a whole
                    if (changed.equals(itemPath) || changed.startsWith(itemPath + "/") || itemPath.startsWith(changed + "/")) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static final List<Rule> RULES = new CopyOnWriteArrayList<>();

    private Faults() {
    }

    public static Rule add(Class<?> type, String name, String itemPath, RuntimeException failure) {
        Writes.count();
        Rule rule = new Rule(type, name, itemPath, failure);
        RULES.add(rule);
        return rule;
    }

    /** Whether any fault is set: the repository proxy reads nothing for a write otherwise. */
    static boolean any() {
        return !RULES.isEmpty();
    }

    /** The rules of the written type, for the name to be read only when one may match. */
    static List<Rule> forType(Class<?> written) {
        List<Rule> out = new ArrayList<>();
        for (Rule rule : RULES) {
            if (rule.matchesType(written)) {
                out.add(rule);
            }
        }
        return out;
    }

    /** Throws the failure of the first rule that matches the write (counting it), else returns. */
    static void check(List<Rule> candidates, String name, boolean modification, Collection<?> deltas) {
        if (modification && onlyOperationExecution(deltas)) {
            return;
        }
        for (Rule rule : candidates) {
            if (rule.matchesName(name) && rule.matchesItem(modification, deltas)) {
                rule.fired.incrementAndGet();
                throw rule.failure;
            }
        }
    }

    /**
     * midPoint's record of the failure on the object ({@code operationExecution}) is written after the failed change
     * and is not the change under test: failing it too would count one failed change twice.
     */
    private static boolean onlyOperationExecution(Collection<?> deltas) {
        if (deltas == null || deltas.isEmpty()) {
            return false;
        }
        for (Object delta : deltas) {
            if (!(delta instanceof ItemDelta)
                    || !EffectsCapture.pathText(((ItemDelta<?, ?>) delta).getPath(), false).startsWith("operationExecution")) {
                return false;
            }
        }
        return true;
    }

    /** The rules set and how often each fired, to go back to ({@link #restore}). */
    static synchronized Object[] capture() {
        List<Rule> rules = new ArrayList<>(RULES);
        return new Object[] { rules, rules.stream().mapToInt(Rule::fired).toArray() };
    }

    @SuppressWarnings("unchecked")
    static synchronized void restore(Object[] captured) {
        List<Rule> rules = captured != null ? (List<Rule>) captured[0] : List.of();
        int[] fired = captured != null ? (int[]) captured[1] : new int[0];
        for (int i = 0; i < rules.size(); i++) {
            rules.get(i).fired.set(fired[i]);
        }
        RULES.clear();
        RULES.addAll(rules);
    }

    static void clearIfStarted() {
        RULES.clear();
    }
}
