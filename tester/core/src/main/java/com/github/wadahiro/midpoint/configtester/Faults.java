package com.github.wadahiro.midpoint.configtester;

import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType;
import com.github.wadahiro.midpoint.tester.internal.Faults.Rule;

/**
 * Faults for one test ({@link MidPointConfigTester#faults()}): a change to one object that fails on demand, for the
 * code under test to meet, without touching it. It is how a batch that continues after an item failed is tested: the
 * objects after the failing one are still changed, the failing one is left as it was, and the task ends as failed.
 *
 * <pre>{@code
 * Faults.Fault fault = t.faults().failChangesOf(OrgType.class, "target-org").fail();
 * t.task("Update orgs").run();
 * assertThat(fault.fired()).isEqualTo(1);
 * }</pre>
 *
 * The write fails where midPoint writes to its repository (before anything of it is stored), so every path of the
 * model meets it: a script's {@code modifyObject}, a recomputation, a task. The tester's own writes ({@code t.raw()},
 * the setup of a test) are not failed, nor is midPoint's record of the failure on the object ({@code operationExecution}). Faults are forgotten after the test, as the HTTP stand-in's answers.
 */
public final class Faults {

    Faults() {
    }

    /**
     * The writes (add, modify, delete) of the object of the type with the name; a subtype is included. A null name:
     * every object of the type. Complete it with {@link ChangesOf#fail()} or {@link ChangesOf#with}.
     */
    public ChangesOf failChangesOf(Class<? extends ObjectType> type, String name) {
        return new ChangesOf(type, name, null);
    }

    public static final class ChangesOf {
        private final Class<? extends ObjectType> type;
        private final String name;
        private final String item;

        ChangesOf(Class<? extends ObjectType> type, String name, String item) {
            this.type = type;
            this.name = name;
            this.item = item;
        }

        /**
         * Only the modifications of the item ({@code extension/someItem}: local names, as in {@code replace(...)}),
         * the item as a whole or something inside it. Not checked for a modification midPoint computes while writing
         * ({@code modifyObjectDynamically}: tasks' and certification's own bookkeeping).
         */
        public ChangesOf item(String path) {
            return new ChangesOf(type, name, path);
        }

        /** Fails them with a {@code SystemException("Injected fault: ...")}. */
        public Fault fail() {
            return with(new com.evolveum.midpoint.util.exception.SystemException(
                    "Injected fault: changes of " + type.getSimpleName() + (name != null ? " " + name : "")
                            + (item != null ? " (" + item + ")" : "")));
        }

        /** Fails them with the exception (thrown as it is). */
        public Fault with(RuntimeException failure) {
            return new Fault(com.github.wadahiro.midpoint.tester.internal.Faults.add(type, name, item, failure));
        }
    }

    /** A fault that was set ({@link ChangesOf#with}). */
    public static final class Fault {
        private final Rule rule;

        Fault(Rule rule) {
            this.rule = rule;
        }

        /** How many writes it made fail so far. */
        public int fired() {
            return rule.fired();
        }

        /** Takes it away, for the rest of the test; {@link #fired()} stays. */
        public void remove() {
            rule.remove();
        }
    }
}
