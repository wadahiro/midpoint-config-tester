package com.github.wadahiro.midpoint.configtester;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.github.wadahiro.midpoint.tester.internal.GuiForms;

/**
 * The page a user in the security policy's {@code flow/postAuthentication} state fills in after logging in
 * ({@link SignIn#postAuthentication}; midPoint 4.8+; its {@code PagePostAuthentication}), run by midPoint's GUI with that
 * login: its fields are the flow's form, its button saves them as the user and then ends the required state. The
 * user needs the authorizations the page needs (reading the form among them). 4.8's captcha is typed as the page
 * generated it and 4.9's honeypot is answered as a person's browser answers it; the page checks both.
 *
 * <p>Immutable: each input returns a new page, {@link #submit} signs in and opens the page anew.
 */
public final class PostAuthenticationPage {

    private final MidPointConfigTester tester;
    private final String user;
    private final String password;
    private final String sequence;
    private final Map<String, Object> items;

    PostAuthenticationPage(MidPointConfigTester tester, String user, String password, String sequence) {
        this(tester, user, password, sequence, Map.of());
    }

    private PostAuthenticationPage(MidPointConfigTester tester, String user, String password, String sequence,
            Map<String, Object> items) {
        this.tester = tester;
        this.user = user;
        this.password = password;
        this.sequence = sequence;
        this.items = items;
    }

    /** The value typed into the item's field ({@code givenName}, {@code extension/site}). */
    public PostAuthenticationPage set(String item, Object value) {
        Map<String, Object> more = new LinkedHashMap<>(items);
        more.put(item, value);
        return new PostAuthenticationPage(tester, user, password, sequence, more);
    }

    public Submit submit() {
        return new Submit(tester.guiFormsOf(user).postAuthentication(user, password, sequence, items));
    }

    /** What the page did when submitted. */
    public static final class Submit {

        private final GuiForms.Registered result;

        Submit(GuiForms.Registered result) {
            this.result = result;
        }

        public boolean saved() {
            return result.saved;
        }

        public List<String> messages() {
            return result.messages;
        }

        public Submit saves() {
            if (!result.saved) {
                throw new AssertionError("The post authentication page does not save: " + result.messages);
            }
            return this;
        }
    }
}
