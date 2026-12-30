package com.github.wadahiro.midpoint.tester.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.wadahiro.midpoint.tester.ResourceOptions;

/** The manifest as read, on its own (no midPoint needed). */
class ManifestTest {

    @TempDir
    Path dir;

    @Test
    void textsReplacedAsTheyAreInTheManifestsOrder() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\n  replace:\n    \"@HOST@\": mail.example.com\n"
                + "    \"<!--TEST-->\": \"\"\n");

        assertThat(m.replace).containsExactly(java.util.Map.entry("@HOST@", "mail.example.com"),
                java.util.Map.entry("<!--TEST-->", ""));
    }

    @Test
    void namingAttributesByObjectClassAndAttributesSchemaHandlingDoesNotName() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\ntargets:\n"
                + "  SCIM: { namingAttribute: { User: userName, Group: displayName },"
                + " attributes: { User: [category, region] }, multiValued: { Group: [tags] },"
                + " keyedValues: { Group: { labels: \"=\" } }, store: { User: { emails: \"values + add\" } } }\n"
                + "  CRM: { namingAttribute: login }\n");

        ResourceOptions scim = m.targets.get("SCIM").options;
        assertThat(scim.namingAttribute()).isNull();
        assertThat(scim.namingAttributeOf("User")).isEqualTo("userName");
        assertThat(scim.namingAttributeOf("Group")).isEqualTo("displayName");
        assertThat(scim.attributes()).extracting(a -> a[0] + "/" + a[1]).containsExactly("User/category",
                "User/region");
        assertThat(scim.storedValues()).extracting(a -> a.objectClass + "/" + a.attribute).containsExactly(
                "Group/tags", "Group/labels", "User/emails");
        assertThat(scim.storedValues().get(1).keySeparator).isEqualTo("=");
        assertThat(scim.storedValues().get(2).expression).isEqualTo("values + add");
        assertThat(m.targets.get("CRM").options.namingAttributeOf("AccountObjectClass")).isEqualTo("login");
    }

    @Test
    void attributesTheTargetSystemGenerates() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\ntargets:\n"
                + "  AD: { generated: { user: { objectSid: \"'S-1-' + sequence\" } } }\n");

        assertThat(m.targets.get("AD").options.generatedAttributes()).singleElement()
                .satisfies(g -> assertThat(g).containsExactly("user", "objectSid", "'S-1-' + sequence"));
        assertThat(read("config:\n  dirs: [objects]\ntargets:\n  AD: { updated: { user: { v: now } } }\n")
                .targets.get("AD").options.updatedAttributes()).singleElement()
                .satisfies(u -> assertThat(u).startsWith("user", "v", "now"));
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntargets:\n"
                + "  HR: { connector: csv, generated: { user: { a: \"1\" } } }\n"))
                .hasMessageContaining("only with connector: mirror");
    }

    @Test
    void attributesNamedByTheHeaderLineOfAFile() throws IOException {
        Files.writeString(dir.resolve("hr.tsv"), "\uFEFFempno\tfirst,name\t\"dept\"\n1\tJ\tSales\n");
        Files.writeString(dir.resolve("crm.csv"), "login|mail\n");

        Manifest m = read("config:\n  dirs: [objects]\ntargets:\n"
                + "  HR: { attributes: { AccountObjectClass: { header: hr.tsv } } }\n"
                + "  CRM: { attributes: { AccountObjectClass: { header: crm.csv, delimiter: \"|\" } } }\n");

        assertThat(m.targets.get("HR").options.attributes()).extracting(a -> a[1])
                .containsExactly("empno", "first,name", "dept");
        assertThat(m.targets.get("CRM").options.attributes()).extracting(a -> a[1]).containsExactly("login", "mail");
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntargets:\n"
                + "  HR: { attributes: { AccountObjectClass: { header: missing.csv } } }\n"))
                .hasMessageContaining("targets.HR.attributes.AccountObjectClass.header: no file");
    }

    @Test
    void anIdentifierTheTargetSystemIssues() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\ntargets:\n"
                + "  Certs: { namingAttribute: certName, identifier: { attribute: certId, value: \"name + '/1'\" } }\n"
                + "  CRM: { identifier: crmId }\n"
                + "  SCIM: { identifier: { User: userId, Group: groupId } }\n");

        assertThat(m.targets.get("Certs").options.identifier()).isEqualTo("certId");
        assertThat(m.targets.get("Certs").options.identifierValue()).isEqualTo("name + '/1'");
        assertThat(m.targets.get("CRM").options.identifierValue()).isNull();
        // by object class, over the resource's
        assertThat(m.targets.get("SCIM").options.identifierOf("User")).isEqualTo("userId");
        assertThat(m.targets.get("SCIM").options.identifierOf("Group")).isEqualTo("groupId");
        assertThat(m.targets.get("SCIM").options.identifierOf("Other")).isNull();
        assertThat(m.targets.get("CRM").options.identifierOf("Any")).isEqualTo("crmId");
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntargets:\n"
                + "  Certs: { identifier: { attribute: certId } }\n"))
                .hasMessageContaining("targets.Certs.identifier: attribute and value");
        assertThat(m.targets.get("Certs").options.identifierAdoptsExisting()).isFalse();
    }

    @Test
    void subdirectoriesListedAsDirectoriesAreFlattenedAsADockerCopyOfThemDoes() throws IOException {
        // COPY config/*/ /opt/midpoint/var/post-initial-objects/
        for (String file : new String[] { "config/roles/200-role.xml", "config/resources/100-resource.xml",
                "config/resources/nested/300-task.xml" }) {
            Files.createDirectories(dir.resolve(file).getParent());
            Files.writeString(dir.resolve(file), "<x/>");
        }

        Manifest m = read("config:\n  dirs: [config/resources, config/roles]\n");

        assertThat(m.sources(null)).containsOnlyKeys("100-resource.xml", "200-role.xml", "nested/300-task.xml");
    }

    @Test
    void theFilesBesideTheFlattenedSubdirectoriesAreListedWithTheirParentExcludingThem() throws IOException {
        // COPY config/* /opt/midpoint/var/post-initial-objects/
        for (String file : new String[] { "config/000-system.xml", "config/roles/200-role.xml" }) {
            Files.createDirectories(dir.resolve(file).getParent());
            Files.writeString(dir.resolve(file), "<x/>");
        }

        Manifest m = read("config:\n  dirs: [config, config/roles]\n  exclude: [\"*/**\"]\n");

        assertThat(m.sources(null)).containsOnlyKeys("000-system.xml", "200-role.xml");
    }

    @Test
    void laterStagesOfTheConfiguration() throws IOException {
        Files.createDirectories(dir.resolve("manual"));
        Manifest m = read("config:\n  dirs: [objects]\n  then:\n    - dirs: [manual]\n    - dirs: [manual]\n"
                + "      processing: full\n");

        assertThat(m.laterStages).hasSize(2);
        assertThat(m.laterStages.get(0).dirs).containsExactly(dir.resolve("manual").normalize());
        assertThat(m.laterStages.get(0).fullProcessing).isFalse();
        assertThat(m.laterStages.get(1).fullProcessing).isTrue();
        assertThat(read("config:\n  dirs: [objects]\n").laterStages).isEmpty();
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\n  then:\n    - dirs: [manual]\n"
                + "      processing: raw\n"))
                .hasMessageContaining("config.then[0].processing: post-initial or full");
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\n  then: [manual]\n"))
                .hasMessageContaining("config.then[0]");
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\n  then:\n    - dirs: [missing]\n"))
                .hasMessageContaining("config.then[0].dirs: ");
    }

    @Test
    void anIdentifierTheTargetSystemHandsBackWhenItIsThere() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\ntargets:\n"
                + "  Certs: { identifier: { attribute: certId, value: \"name\", existing: adopt } }\n");

        assertThat(m.targets.get("Certs").options.identifierAdoptsExisting()).isTrue();
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntargets:\n"
                + "  Certs: { identifier: { attribute: certId, value: \"name\", existing: keep } }\n"))
                .hasMessageContaining("targets.Certs.identifier.existing: reject or adopt");
    }

    @Test
    void midPointsConstants() throws IOException {
        assertThat(read("config:\n  dirs: [objects]\nconstants: { tenant: 13, host: a.example.com }\n").constants)
                .containsExactly(java.util.Map.entry("tenant", "13"), java.util.Map.entry("host", "a.example.com"));
        assertThat(read("config:\n  dirs: [objects]\n").constants).isEmpty();
    }

    @Test
    void httpServicesTheTesterStandsInFor() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\nhttp:\n  redirect: [\"https://hooks.example.com\"]\n");
        assertThat(m.httpRedirect).containsExactly("https://hooks.example.com");
        assertThat(read("config:\n  dirs: [objects]\n").httpRedirect).isEmpty();
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\nhttp: { redirect: [hooks.example.com] }\n"))
                .hasMessageContaining("http.redirect: a URL prefix with a scheme and a host");
    }

    @Test
    void anEmptyTextCannotBeReplaced() throws IOException {
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\n  replace: { \"\": x }\n"))
                .hasMessageContaining("config.replace: an empty text cannot be replaced");
    }

    @Test
    void theRemovedTasksKeySaysToDeleteIt() {
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntasks: { recurring: held }\n"))
                .hasMessageContaining("tasks: removed, delete it");
    }

    @Test
    void theTimeZoneOfTheServer() throws IOException {
        assertThat(read("config:\n  dirs: [objects]\ntimeZone: Asia/Tokyo\n").timeZone)
                .isEqualTo(java.time.ZoneId.of("Asia/Tokyo"));
        assertThat(read("config:\n  dirs: [objects]\n").timeZone).isNull();
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntimeZone: JST+9\n"))
                .hasMessageContaining("timeZone: a time zone (an IANA ID, e.g. Asia/Tokyo), not JST+9");
    }

    @Test
    void aRealSystemTheTestProvides() throws IOException {
        Manifest m = read("config:\n  dirs: [objects]\ntargets:\n"
                + "  AD: { connector: real, system: java.lang.String, properties: { host: \"samba.local\", port: 636 } }\n"
                + "  Files: { connector: real, restore: none }\n");

        assertThat(m.targets.get("AD").connector).isEqualTo("real");
        assertThat(m.targets.get("AD").options.real().provided()).isTrue();
        assertThat(m.targets.get("AD").options.real().properties).containsEntry("host", "samba.local")
                .containsEntry("port", "636");
        // the class is made when the resource loads
        assertThatThrownBy(() -> m.targets.get("AD").options.real().system())
                .hasMessageContaining("targets.AD.system: java.lang.String is no RealSystem");
        assertThat(m.targets.get("Files").options.real().system())
                .isSameAs(com.github.wadahiro.midpoint.tester.ResourceOptions.NO_RESTORE);
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntargets:\n  AD: { connector: real }\n"))
                .hasMessageContaining("targets.AD: a real system the tester restores");
        assertThatThrownBy(() -> read("config:\n  dirs: [objects]\ntargets:\n  AD: { connector: ldap, restore: none }\n"))
                .hasMessageContaining("targets.AD.restore: only with connector: real");
    }

    private Manifest read(String yaml) throws IOException {
        Files.createDirectories(dir.resolve("objects"));
        Path file = dir.resolve("midpoint-config-tester.yaml");
        Files.writeString(file, yaml);
        return Manifest.read(file);
    }
}
