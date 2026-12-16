package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;

import com.github.wadahiro.midpoint.tester.internal.Checkpoint;

/**
 * A change that fails on demand ({@code t.faults()}, the sample deployment {@code scenarios/library}): only the
 * matching object's changes fail, and the others go on; the fault is counted, can be removed, is forgotten after the test
 * and goes back with a checkpoint.
 */
@MidPointConfigTest("classpath:scenarios/library/midpoint-config-tester.yaml")
class FaultScenarioTest {

    @Test
    void onlyTheChangesOfTheNamedObjectFail(MidPointConfigTester t) {
        t.user("alice").add();
        t.user("bob").add();
        Faults.Fault fault = t.faults().failChangesOf(UserType.class, "bob").fail();

        assertThatThrownBy(() -> t.user("bob").assign("Labelled")).hasStackTraceContaining("Injected fault");
        t.user("alice").assign("Labelled");

        t.user("bob").hasNoAssignment("Labelled");
        t.user("alice").hasAssignment("Labelled");
        assertThat(fault.fired()).isEqualTo(1);

        fault.remove();
        t.user("bob").assign("Labelled");
        t.user("bob").hasAssignment("Labelled");
        assertThat(fault.fired()).isEqualTo(1);
    }

    @Test
    void aGivenExceptionIsThrownAsItIs(MidPointConfigTester t) {
        t.user("bob").add();
        t.faults().failChangesOf(UserType.class, "bob").item("assignment")
                .with(new IllegalStateException("disk full"));

        assertThatThrownBy(() -> t.user("bob").assign("Labelled")).hasStackTraceContaining("disk full");
    }

    @Test
    void anItemThatIsNotChangedDoesNotFail(MidPointConfigTester t) {
        t.user("bob").add();
        Faults.Fault fault = t.faults().failChangesOf(UserType.class, "bob").item("title").fail();

        t.user("bob").assign("Labelled");

        assertThat(fault.fired()).isZero();
    }

    @Test
    void aFaultOfAnEarlierTestIsGone(MidPointConfigTester t) {
        t.user("bob").add();
        t.user("bob").assign("Labelled");
        t.user("bob").hasAssignment("Labelled");
    }

    @Test
    void aRestoreGoesBackToTheFaultsOfTheCheckpoint(MidPointConfigTester t) {
        t.user("bob").add();
        Checkpoint checkpoint = t.deployment().checkpoint();
        try {
            Faults.Fault fault = t.faults().failChangesOf(UserType.class, "bob").fail();
            assertThatThrownBy(() -> t.user("bob").assign("Labelled")).hasStackTraceContaining("Injected fault");

            t.deployment().restore(checkpoint);

            t.user("bob").assign("Labelled");
            t.user("bob").hasAssignment("Labelled");
            assertThat(fault.fired()).isEqualTo(1);
        } finally {
            t.deployment().release(checkpoint);
        }
    }
}
