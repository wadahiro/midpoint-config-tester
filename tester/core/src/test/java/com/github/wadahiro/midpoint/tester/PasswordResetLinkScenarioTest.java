package com.github.wadahiro.midpoint.tester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.configtester.MidPointConfigTest;
import com.github.wadahiro.midpoint.configtester.MidPointConfigTester;
import com.github.wadahiro.midpoint.configtester.SignIn;
import com.github.wadahiro.midpoint.configtester.ResetPasswordPage;

/**
 * A mailed password reset link ({@code openPasswordResetLink}), the login form ({@code signIn}) and the post
 * authentication page, over the bare deployment with fixtures/password-link: a mail nonce sequence, a password policy
 * of at least 10 characters, a profile form for users in {@code proposed} and a template making them {@code active}.
 * 4.0 and 4.4 refuse the calls.
 */
@MidPointConfigTest(Fixtures.BARE)
class PasswordResetLinkScenarioTest {

    private static final String LINK =
            "https://idm.example.com/midpoint/auth/resetPassword?user=jdoe&token=link-token-0123456789abcdefgh";
    private static final String PASSWORD = "New.pass-12345";
    private static final String INVITED = "invited@example.com";

    private static boolean setUp(MidPointConfigTester t) {
        if (t.midpoint().line().equals("4.0") || t.midpoint().line().equals("4.4")) {
            assertThatThrownBy(() -> t.openPasswordResetLink(LINK).open())
                    .isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("4.8");
            return false;
        }
        t.midpoint().importObject(new File(Fixtures.dir("password-link"), "objects.xml"));
        return true;
    }

    @Test
    void theLinksPasswordSignsIn(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        t.openPasswordResetLink(LINK).newPassword(PASSWORD).submit().saves();

        t.signIn("jdoe", PASSWORD).succeeds();
        t.signIn("jdoe", "Wrong.pass-12345").fails();
        assertThat(t.signIn("jdoe", PASSWORD).asksPostAuthentication()).isFalse();
    }

    @Test
    void aRefusalSaysWhy(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        t.openPasswordResetLink(LINK).newPassword(PASSWORD).submit().saves();

        t.signIn("jdoe", "Wrong.pass-12345").failsWith(SignIn.Refusal.BAD_CREDENTIALS);
        t.signIn("nobody", PASSWORD).failsWith(SignIn.Refusal.UNKNOWN_USER);
        // the policy locks out after three failures; one is made above
        t.signIn("jdoe", "Wrong.pass-12345").fails();
        t.signIn("jdoe", "Wrong.pass-12345").fails();
        t.signIn("jdoe", PASSWORD).failsWith(SignIn.Refusal.LOCKED);
        assertThatThrownBy(() -> t.signIn("jdoe", PASSWORD).failsWith(SignIn.Refusal.BAD_CREDENTIALS))
                .hasMessageContaining("LOCKED");
    }

    @Test
    void aSuffixOfNoSequenceFails(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        t.openPasswordResetLink(LINK).newPassword(PASSWORD).submit().saves();

        t.signIn("jdoe", PASSWORD, "default").succeeds();
        t.signIn("jdoe", PASSWORD, "second").succeeds();
        assertThatThrownBy(() -> t.signIn("jdoe", PASSWORD, "no-such-suffix"))
                .hasMessageContaining("No authentication sequence has urlSuffix 'no-such-suffix'");
    }

    @Test
    void aWrongTokenOrAnUnknownUserIsRefused(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        t.openPasswordResetLink(LINK + "x").refused();
        t.openPasswordResetLink(LINK.replace("jdoe", "nobody")).refused();
    }

    /** The link logs the user in, but the page needs #resetPassword from a role. */
    @Test
    void aUserWithoutTheResetPasswordAuthorizationCannotOpenThePage(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        assertThatThrownBy(() -> t.openPasswordResetLink(
                LINK.replace("jdoe", "noauthz").replace("link-token-0123456789abcdefgh", "other-token-0123456789abcdefg"))
                .open()).isInstanceOf(AssertionError.class).hasMessageContaining("may not open");
    }

    /** midPoint removes the nonce as the link authenticates: opening it uses it up, saving or not. */
    @Test
    void theLinkWorksOnce(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        ResetPasswordPage page = t.openPasswordResetLink(LINK);
        page.open();

        t.openPasswordResetLink(LINK).refused();
        page.newPassword(PASSWORD).submit().saves();
    }

    @Test
    void thePolicyAndTheRepetitionRefuseAndTheOpenPageTakesAnother(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        ResetPasswordPage page = t.openPasswordResetLink(LINK);

        page.newPassword("short").submit().rejects();
        page.newPassword(PASSWORD, "other").submit().rejects();
        t.signIn("jdoe", "short").fails();

        page.newPassword(PASSWORD).submit().saves();
    }

    @Test
    void theLinkIsAcceptedWithinTheNoncesMaxAge(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        t.clock().advance("PT23H");

        t.openPasswordResetLink(LINK).open();
    }

    @Test
    void anExpiredLinkIsRefused(MidPointConfigTester t) {
        if (!setUp(t)) {
            return;
        }
        t.clock().advance("P2D");

        t.openPasswordResetLink(LINK).refused();
    }

    @Test
    void anInvitedUserFollowsTheMailedLinkSignsInAndFillsInTheProfile(MidPointConfigTester t) throws Exception {
        if (!setUp(t)) {
            return;
        }
        t.midpoint().importObject(new File(Fixtures.dir("password-link"), "system-configuration.xml"));
        t.midpoint().importObject(new File(Fixtures.dir("password-link"), "invited.xml"));
        Matcher link = Pattern.compile("https://\\S+").matcher(t.mails().to(INVITED).single().body());
        assertThat(link.find()).isTrue();

        t.openPasswordResetLink(link.group()).newPassword(PASSWORD).submit().saves();
        t.signIn(INVITED, PASSWORD).postAuthentication()
                .set("givenName", "Ina").set("familyName", "Vited").submit().saves();

        assertThat(t.midpoint().user(INVITED).getLifecycleState()).isEqualTo("active");
        assertThat(t.signIn(INVITED, PASSWORD).succeeds().asksPostAuthentication()).isFalse();
    }
}
