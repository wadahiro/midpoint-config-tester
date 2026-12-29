package com.github.wadahiro.midpoint.tester.internal;

/** midPoint did not accept a mailed link. */
public final class LinkRefused extends AssertionError {
    LinkRefused(String message) {
        super(message);
    }
}
