package com.github.wadahiro.midpoint.tester.internal;

import java.util.List;

import com.evolveum.midpoint.prism.PrismContext;

/** Resources do not inherit ({@code <super>}) before midPoint 4.6. */
final class ResourceMerge {

    private ResourceMerge() {
    }

    static String merge(PrismContext prismContext, List<String> chain) {
        return chain.get(0);
    }
}
