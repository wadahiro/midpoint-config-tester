package com.github.wadahiro.midpoint.tester.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * When a reset keeps midPoint's provisioning caches, on its own (no midPoint needed): the caches match the rows of the
 * resources and connectors they were built from, and a reset to a state of those same rows keeps them, whichever
 * snapshot it is; a write of such a row in between, or a database not known, clears them.
 */
class ProvisioningCachesTest {

    @AfterEach
    void forget() {
        ProvisioningCaches.nowInLineWith(null);
    }

    @Test
    void aResetToTheLastSnapshotKeepsTheCaches() {
        Object s1 = ProvisioningCaches.snapshotTaken();
        assertThat(ProvisioningCaches.resetStarts(s1)).isTrue();
    }

    @Test
    void aResetToAnOlderSnapshotOfTheSameRowsKeepsThem() {
        Object s1 = ProvisioningCaches.snapshotTaken();
        Object s2 = ProvisioningCaches.snapshotTaken();      // another snapshot, no resource written in between
        assertThat(s2).isSameAs(s1);
        assertThat(ProvisioningCaches.resetStarts(s1)).isTrue();
        ProvisioningCaches.nowInLineWith(s1);
        assertThat(ProvisioningCaches.resetStarts(s2)).isTrue();
    }

    @Test
    void aResetToASnapshotOfOtherRowsClearsThemAndAnotherResetBackKeepsThemAgain() {
        Object s1 = ProvisioningCaches.snapshotTaken();
        ProvisioningCaches.changed();                         // a resource written
        Object s2 = ProvisioningCaches.snapshotTaken();       // a snapshot of the changed rows
        assertThat(s2).isNotSameAs(s1);

        assertThat(ProvisioningCaches.resetStarts(s1)).isFalse();   // the caches hold the changed rows
        ProvisioningCaches.nowInLineWith(s1);
        assertThat(ProvisioningCaches.resetStarts(s1)).isTrue();    // built again from the rows of s1
        assertThat(ProvisioningCaches.resetStarts(s2)).isFalse();   // s2 has other rows
    }

    @Test
    void aWriteSinceTheSnapshotClearsThemEvenWhenTheResetGoesToIt() {
        Object s1 = ProvisioningCaches.snapshotTaken();
        ProvisioningCaches.changed();
        assertThat(ProvisioningCaches.resetStarts(s1)).isFalse();
        ProvisioningCaches.nowInLineWith(s1);
        assertThat(ProvisioningCaches.resetStarts(s1)).isTrue();
    }

    @Test
    void aWriteAndThenARestoreOfTheOldRowsDoesNotMakeTheNewerSnapshotKeepThem() {
        Object s1 = ProvisioningCaches.snapshotTaken();
        ProvisioningCaches.changed();
        Object s2 = ProvisioningCaches.snapshotTaken();
        ProvisioningCaches.nowInLineWith(s1);                 // the database is the rows of s1 again
        assertThat(ProvisioningCaches.resetStarts(s2)).isFalse();
    }

    @Test
    void aDatabaseNotKnownKeepsNothing() {
        ProvisioningCaches.nowInLineWith(null);
        assertThat(ProvisioningCaches.resetStarts(null)).isFalse();
        Object s = ProvisioningCaches.snapshotTaken();
        ProvisioningCaches.nowInLineWith(null);               // another database (a restored dump)
        assertThat(ProvisioningCaches.resetStarts(s)).isFalse();
    }
}
