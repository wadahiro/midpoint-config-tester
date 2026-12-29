package com.github.wadahiro.midpoint.configtester;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.wadahiro.midpoint.tester.internal.GuiForms;
import com.github.wadahiro.midpoint.tester.internal.LinkRefused;
import com.github.wadahiro.midpoint.tester.internal.OpenedLink;

/**
 * The page a mailed password reset link opens ({@link MidPointConfigTester#openPasswordResetLink}; midPoint 4.8+), as
 * one who is not logged in opens it: the link followed through midPoint's security filter chain (the deployment's
 * authentication sequence of the reset password channel, its mail nonce module, the nonce's policy), then the GUI's
 * {@code PageResetPassword} run with what the link authenticated. The scheme, the host and the context path of the
 * link are not looked at; the path from {@code /auth/} on is what the sequence must match.
 *
 * <pre>{@code
 * t.openPasswordResetLink(link).newPassword("New.12345").submit().saves()
 * }</pre>
 *
 * Immutable: each input returns a new page. The link is followed once, at the first {@link #open}, {@link #submit} or
 * {@link #refused}, and the pages made from this one keep that login, as a browser keeps its session: midPoint removes
 * the nonce as it authenticates, so another {@link MidPointConfigTester#openPasswordResetLink} of the same link is
 * refused, even when nothing was saved.
 */
public final class ResetPasswordPage {

    private static final Pattern USER = Pattern.compile("[?&]user=([^&#]*)");

    private final MidPointConfigTester tester;
    private final String link;
    private final OpenedLink opened;
    private final String newPassword;
    private final String repeatedPassword;

    ResetPasswordPage(MidPointConfigTester tester, String link) {
        this(tester, new OpenedLink(link), null, null);
    }

    private ResetPasswordPage(MidPointConfigTester tester, OpenedLink opened, String newPassword,
            String repeatedPassword) {
        this.tester = tester;
        this.opened = opened;
        this.link = opened.link;
        this.newPassword = newPassword;
        this.repeatedPassword = repeatedPassword;
    }

    /** The new password typed into both of its fields. */
    public ResetPasswordPage newPassword(String password) {
        return new ResetPasswordPage(tester, opened, password, null);
    }

    /** The new password typed into its first field and the repetition into the second. */
    public ResetPasswordPage newPassword(String password, String repeated) {
        return new ResetPasswordPage(tester, opened, password, repeated);
    }

    /** The page as it shows after the inputs, nothing saved. Fails when midPoint does not accept the link. */
    public SelfCredentialsPage.View open() {
        SelfCredentialsPage.View view = new SelfCredentialsPage.View(gui().credentials(spec(), false));
        tester.read("password reset page of " + user(), view::toString);
        return view;
    }

    /** Change password pressed with the inputs. Fails when midPoint does not accept the link. */
    public SelfCredentialsPage.Submit submit() {
        return new SelfCredentialsPage.Submit(new SelfCredentialsPage.View(gui().credentials(spec(), true)));
    }

    /**
     * midPoint does not accept the link (a wrong or used token, an expired nonce, an unknown user); fails when it
     * does.
     */
    public void refused() {
        try {
            open();
        } catch (LinkRefused expected) {
            return;
        }
        throw new AssertionError("midPoint accepts the link " + link);
    }

    private String user() {
        Matcher matcher = USER.matcher(link);
        if (!matcher.find()) {
            throw new AssertionError("Not a password reset link (no user parameter): " + link);
        }
        return URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
    }

    private GuiForms gui() {
        return tester.guiFormsOf(user());
    }

    private GuiForms.CredentialsSpec spec() {
        return new GuiForms.CredentialsSpec(user(), null, newPassword, repeatedPassword, Map.of(), opened);
    }
}
