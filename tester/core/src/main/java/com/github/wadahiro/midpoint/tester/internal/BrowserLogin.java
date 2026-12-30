package com.github.wadahiro.midpoint.tester.internal;

/** What midPoint's filter chain answered a browser's login (a mailed link, the login form). */
final class BrowserLogin {
    /** The authentication the session holds, or null: refused. */
    final org.springframework.security.core.Authentication authentication;
    /** Where the browser is sent, or null. */
    final String redirect;
    /** Why it was refused, or null. */
    final String failure;
    /** The class of the refusal's exception (simple name), or null. */
    String failureType;
    /** The status of the page it is sent to, 0: none requested. */
    final int pageStatus;

    BrowserLogin(org.springframework.security.core.Authentication authentication, String redirect, String failure,
            int pageStatus) {
        this.pageStatus = pageStatus;
        this.authentication = authentication;
        this.redirect = redirect;
        this.failure = failure;
    }
}
