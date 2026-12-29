package com.github.wadahiro.midpoint.tester.internal;

/**
 * A mailed link and the login it gave. midPoint removes the nonce as it authenticates, so a link is followed once and
 * its page uses that login again, as a browser keeps its session.
 */
public final class OpenedLink {
    public final String link;
    /** Null until followed (and after a refusal). */
    BrowserLogin login;

    public OpenedLink(String link) {
        this.link = link;
    }
}
