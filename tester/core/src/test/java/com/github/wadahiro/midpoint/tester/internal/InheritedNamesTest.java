package com.github.wadahiro.midpoint.tester.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URISyntaxException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** The typed names of a resource that inherits (no midPoint needed). */
class InheritedNamesTest {

    @Test
    void theAttributesOfTheWholeChain() throws URISyntaxException {
        NamesModel names = NamesModel.read(Path.of(
                getClass().getResource("/scenarios/inherited/midpoint-config-tester.yaml").toURI()));

        // sn is the child's, dn and cn are only its ancestors'
        assertThat(names.group("attributes:Child")).extracting(n -> n.name).contains("dn", "cn", "sn");
    }
}
