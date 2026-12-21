package com.github.wadahiro.midpoint.tester.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * When a login is put back and when it is built again, on its own (no midPoint needed): the epoch of the repository,
 * replaced by every write but a task's or a node's, and brought back by a reset to the snapshot of that epoch.
 */
class LoginCacheTest {

    private final AtomicInteger builds = new AtomicInteger();

    @BeforeEach
    void caching() {
        // -Dtester.loginCache=off|verify builds every login: nothing here to test
        org.junit.jupiter.api.Assumptions.assumeTrue(LoginCache.caching());
    }

    @BeforeEach
    @AfterEach
    void clean() {
        LoginCache.forget();
        SecurityContextHolder.clearContext();
    }

    private boolean login(String user, Object clock) throws Exception {
        return LoginCache.login(user, clock, () -> {
            builds.incrementAndGet();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user + "#" + builds.get(), null));
        });
    }

    @Test
    void aSecondLoginInTheSameEpochIsPutBack() throws Exception {
        assertThat(login("a", "c")).isFalse();
        Object first = SecurityContextHolder.getContext().getAuthentication();
        assertThat(login("a", "c")).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(first);
        assertThat(builds).hasValue(1);
    }

    @Test
    void everyUserHasItsOwnLogin() throws Exception {
        login("a", "c");
        login("b", "c");
        assertThat(login("a", "c")).isTrue();
        assertThat(login("b", "c")).isTrue();
        assertThat(builds).hasValue(2);
    }

    @Test
    void anyWriteMakesTheNextLoginBuild() throws Exception {
        login("a", "c");
        LoginCache.written("ShadowType");
        assertThat(login("a", "c")).isFalse();
        assertThat(login("a", "c")).isTrue();
        LoginCache.written(null);
        assertThat(login("a", "c")).isFalse();
    }

    @Test
    void aTaskOrNodeWriteDoesNot() throws Exception {
        login("a", "c");
        LoginCache.written("TaskType");
        LoginCache.written("NodeType");
        assertThat(login("a", "c")).isTrue();
    }

    @Test
    void anotherClockBuilds() throws Exception {
        login("a", "c1");
        assertThat(login("a", "c2")).isFalse();
        assertThat(login("a", "c2")).isTrue();
    }

    @Test
    void aLoginBuiltWhileAWriteHappenedIsNotKept() throws Exception {
        boolean cached = LoginCache.login("a", "c", () -> {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("a", null));
            LoginCache.written("UserType");
        });
        assertThat(cached).isFalse();
        assertThat(login("a", "c")).isFalse();
    }

    @Test
    void aResetToTheSnapshotBringsItsLoginsBack() throws Exception {
        login("a", "c");
        long snapshot = LoginCache.snapshotTaken();
        LoginCache.written("UserType");
        login("a", "c");
        // the reset: the database restored, then nothing written
        LoginCache.databaseRestored();
        LoginCache.restoredTo(snapshot);
        assertThat(login("a", "c")).isTrue();
        assertThat(builds).hasValue(2);
    }

    @Test
    void aResetThatWrittenSomethingDoesNotBringTheEpochBack() throws Exception {
        login("a", "c");
        long snapshot = LoginCache.snapshotTaken();
        LoginCache.databaseRestored();
        LoginCache.written("RoleType");
        LoginCache.restoredTo(snapshot);
        assertThat(login("a", "c")).isFalse();
    }

    @Test
    void aDumpRestoreForgetsEverything() throws Exception {
        login("a", "c");
        long snapshot = LoginCache.snapshotTaken();
        LoginCache.forget();
        LoginCache.restoredTo(snapshot);
        assertThat(login("a", "c")).isFalse();
    }

    @Test
    void aSnapshotTakenBeforeADumpRestoreKeepsItsLoginsAfterwards() throws Exception {
        login("a", "c");
        long snapshot = LoginCache.snapshotTaken();
        LoginCache.forget();
        // a reset to that snapshot builds the login once, in the snapshot's epoch ...
        LoginCache.restoredTo(snapshot);
        assertThat(login("a", "c")).isFalse();
        // ... and a later reset to it brings it back, though a login of another epoch came between
        LoginCache.written("UserType");
        login("a", "c");
        LoginCache.databaseRestored();
        LoginCache.restoredTo(snapshot);
        assertThat(login("a", "c")).isTrue();
    }

    @Test
    void theLoginsOfAReleasedSnapshotGo() throws Exception {
        login("a", "c");
        long snapshot = LoginCache.snapshotTaken();
        LoginCache.written("UserType");
        login("a", "c");
        assertThat(LoginCache.entries()).isEqualTo(2);
        LoginCache.snapshotReleased(snapshot);
        // the login of the snapshot's epoch is no use any more: no reset comes back to it; the one of now stays
        assertThat(LoginCache.entries()).isEqualTo(1);
        assertThat(login("a", "c")).isTrue();
    }

    @Test
    void manySnapshotsAndTheirLoginsDoNotPileUp() throws Exception {
        for (int i = 0; i < 50; i++) {
            LoginCache.written("UserType");
            login("a", "c");
            long snapshot = LoginCache.snapshotTaken();
            LoginCache.written("UserType");
            login("a", "c");
            LoginCache.snapshotReleased(snapshot);
        }
        assertThat(LoginCache.entries()).isEqualTo(1);
    }

    @Test
    void theLoginsOfEpochsNothingCanBringBackDoNotPileUp() throws Exception {
        // every test makes users of its own, and each logs in once, in the epoch of its test
        for (int i = 0; i < 50; i++) {
            LoginCache.written("UserType");
            login("user" + i, "c");
        }
        // a login of an epoch that is not the one now, and no snapshot's, is of no use to anything
        assertThat(LoginCache.entries()).isEqualTo(1);
    }

    @Test
    void theLoginsOfASnapshotsEpochStayForEveryUserUntilItIsReleased() throws Exception {
        login("a", "c");
        login("b", "c");
        long snapshot = LoginCache.snapshotTaken();
        for (int i = 0; i < 5; i++) {
            LoginCache.written("UserType");
            login("user" + i, "c");
        }
        // a and b of the snapshot's epoch, and the last one of now
        assertThat(LoginCache.entries()).isEqualTo(3);
        LoginCache.databaseRestored();
        LoginCache.restoredTo(snapshot);
        assertThat(login("a", "c")).isTrue();
        assertThat(login("b", "c")).isTrue();
        LoginCache.snapshotReleased(snapshot);
    }

    @Test
    void twoSnapshotsOfOneEpochKeepItsLoginsUntilTheLastIsReleased() throws Exception {
        login("a", "c");
        long one = LoginCache.snapshotTaken();
        long two = LoginCache.snapshotTaken();
        assertThat(two).isEqualTo(one);
        LoginCache.written("UserType");
        login("a", "c");
        LoginCache.snapshotReleased(one);
        assertThat(LoginCache.entries()).isEqualTo(2);
        // the other can still be reset to
        LoginCache.databaseRestored();
        LoginCache.restoredTo(two);
        assertThat(login("a", "c")).isTrue();
        LoginCache.written("UserType");
        LoginCache.snapshotReleased(two);
        assertThat(LoginCache.entries()).isEqualTo(1);
    }

    @Test
    void releasingTheSnapshotOfTheEpochNowKeepsItsLogin() throws Exception {
        login("a", "c");
        long snapshot = LoginCache.snapshotTaken();
        LoginCache.snapshotReleased(snapshot);
        // nothing written since: the login is of the state that is there now
        assertThat(login("a", "c")).isTrue();
        assertThat(LoginCache.entries()).isEqualTo(1);
    }

    @Test
    void theFingerprintIgnoresIdentityHashes() {
        UsernamePasswordAuthenticationToken one = new UsernamePasswordAuthenticationToken("p@1a2b3c4d", null);
        UsernamePasswordAuthenticationToken two = new UsernamePasswordAuthenticationToken("p@99887766", null);
        assertThat(LoginCache.fingerprint(one)).isEqualTo(LoginCache.fingerprint(two));
    }
}
