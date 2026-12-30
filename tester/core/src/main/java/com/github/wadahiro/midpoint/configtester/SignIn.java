package com.github.wadahiro.midpoint.configtester;

import com.github.wadahiro.midpoint.tester.internal.GuiForms;

/**
 * A login at the login form of an authentication sequence ({@link MidPointConfigTester#signIn}; midPoint 4.8+), through
 * midPoint's security filter chain: the deployment's sequence, modules, credential policy and lockout. It is a login:
 * midPoint records it on the user. A login in front of midPoint (a proxy's header, SSO) is not this.
 *
 * <pre>{@code
 * t.signIn("jdoe", "New.12345").succeeds()
 * t.signIn("jdoe", "wrong").fails()
 * t.signIn("jdoe", "New.12345").postAuthentication().set("givenName", "John").submit().saves()
 * }</pre>
 */
public final class SignIn {

    /** Why midPoint refused a login, by the exception of its authentication. */
    public enum Refusal {
        /** A wrong password (the login page says the same for an unknown user). */
        BAD_CREDENTIALS("BadCredentialsException"),
        UNKNOWN_USER("UsernameNotFoundException"),
        /** Locked out: said even for the right password. */
        LOCKED("LockedException"),
        /** Disabled, or not allowed to log in (no authorization, a required assignment missing). */
        DISABLED("DisabledException"),
        CREDENTIALS_EXPIRED("CredentialsExpiredException"),
        NO_CREDENTIALS("AuthenticationCredentialsNotFoundException"),
        OTHER("");

        private final String exception;

        Refusal(String exception) {
            this.exception = exception;
        }
    }

    private final MidPointConfigTester tester;
    private final String user;
    private final String password;
    private final String sequence;
    private final GuiForms.SignedIn answer;

    SignIn(MidPointConfigTester tester, String user, String password, String sequence) {
        this.tester = tester;
        this.user = user;
        this.password = password;
        this.sequence = sequence;
        this.answer = tester.guiFormsOf(user).signIn(user, password, sequence);
    }

    /** Whether midPoint accepted the login. */
    public boolean accepted() {
        return answer.accepted;
    }

    public SignIn succeeds() {
        if (!answer.accepted) {
            throw new AssertionError(user + " cannot sign in: " + refusal() + " (" + answer.failure + ")");
        }
        return this;
    }

    public SignIn fails() {
        if (answer.accepted) {
            throw new AssertionError(user + " can sign in");
        }
        return this;
    }

    /** Why midPoint refused the login, or null when it accepted it. */
    public Refusal refusal() {
        if (answer.accepted) {
            return null;
        }
        for (Refusal refusal : Refusal.values()) {
            if (refusal.exception.equals(answer.failureType)) {
                return refusal;
            }
        }
        return Refusal.OTHER;
    }

    /** The login is refused for this reason ({@code t.signIn("jdoe", "x").failsWith(SignIn.Refusal.LOCKED)}). */
    public SignIn failsWith(Refusal expected) {
        fails();
        if (refusal() != expected) {
            throw new AssertionError(user + ": expected the login refused as " + expected + " but it was "
                    + refusal() + " (" + answer.failure + ")");
        }
        return this;
    }

    /** Whether midPoint sends the user on to the post authentication page (the security policy's flow). */
    public boolean asksPostAuthentication() {
        return answer.accepted && answer.redirect != null && answer.redirect.endsWith("/self/postAuthentication");
    }

    /** The page midPoint sends the user on to; fails at {@link PostAuthenticationPage#submit} when it does not. */
    public PostAuthenticationPage postAuthentication() {
        succeeds();
        return new PostAuthenticationPage(tester, user, password, sequence);
    }
}
