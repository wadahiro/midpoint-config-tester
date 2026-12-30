package com.github.wadahiro.midpoint.tester.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.tester.ResourceOptions;
import com.github.wadahiro.midpoint.tester.mirror.MatchingRule;
import com.github.wadahiro.midpoint.tester.mirror.MirrorClass;
import com.github.wadahiro.midpoint.tester.mirror.MirrorObject;
import com.github.wadahiro.midpoint.tester.mirror.MirrorResource;

/** The resource-to-mirror transform on its own (no midPoint needed). */
class MirrorResourceXmlTest {

    static final String HEAD = "<resource oid='r1' xmlns='http://midpoint.evolveum.com/xml/ns/public/common/common-3'"
            + " xmlns:ri='http://midpoint.evolveum.com/xml/ns/public/resource/instance-3'"
            + " xmlns:icfs='http://midpoint.evolveum.com/xml/ns/public/connector/icf-1/resource-schema-3'"
            + " xmlns:xsd='http://www.w3.org/2001/XMLSchema'"
            + " xmlns:ra='http://midpoint.evolveum.com/xml/ns/public/resource/annotation-3'"
            + " xmlns:a='http://prism.evolveum.com/xml/ns/public/annotation-3'><name>R</name>"
            + "<connectorRef oid='real-connector'/><connectorConfiguration><x/></connectorConfiguration>";

    /** A mirror of an AD connector's resource makes what the directory makes, in the declared types. */
    @Test
    void whatActiveDirectoryMakesOnCreate() {
        String ad = SCIM_LIKE.replace("<connectorConfiguration><x/></connectorConfiguration>",
                "<connectorConfiguration><configurationProperties><ad:host xmlns:ad='http://midpoint.evolveum.com/xml/"
                        + "ns/public/connector/icf-1/bundle/com.evolveum.polygon.connector-ldap/com.evolveum.polygon."
                        + "connector.ldap.ad.AdLdapConnector'>dc</ad:host></configurationProperties>"
                        + "</connectorConfiguration>")
                .replace("<xsd:element name='userName'/>", "<xsd:element name='userName'/>"
                        + "<xsd:element name='objectSid' type='xsd:base64Binary'/>"
                        + "<xsd:element name='objectGUID' type='xsd:string'/>"
                        + "<xsd:element name='whenCreated' type='xsd:dateTime'/>"
                        + "<xsd:element name='uSNCreated' type='xsd:long'/>");
        MirrorResource mirror = new MirrorResource("ad");
        MirrorResourceXml r = transform(ad);
        mirror.define(r.classes, r.references, false);
        MirrorClass user = r.classes.stream().filter(c -> c.midPointName.equals("User")).findFirst().orElseThrow();
        MirrorResource.Snapshot empty = mirror.capture();

        MirrorObject first = added(mirror, user, "a");
        assertThat((byte[]) first.attributes.get("objectSid").get(0)).hasSize(28).startsWith(1, 5, 0, 0, 0, 0, 0, 5);
        assertThat(first.attributes.get("whenCreated").get(0)).isInstanceOf(java.time.ZonedDateTime.class);
        assertThat(first.attributes.get("uSNCreated").get(0)).isEqualTo(10001L);
        assertThat(first.attributes).containsKey("objectGUID");
        assertThat(added(mirror, user, "b").attributes.get("uSNCreated")).containsExactly(10002L);
        mirror.restore(empty);
        assertThat(added(mirror, user, "c").attributes.get("uSNCreated")).containsExactly(10001L);

        // the deployment cache carries the content and the count to another JVM
        MirrorResource other = new MirrorResource("ad-2");
        other.define(r.classes, r.references, false);
        other.restorePersistentObjects(serialized(mirror.persistentObjects()));
        assertThat(other.findByName(user, "c").attributes.get("uSNCreated")).containsExactly(10001L);
        assertThat((byte[]) other.findByName(user, "c").attributes.get("objectSid").get(0)).hasSize(28);
        assertThat(added(other, user, "c2").attributes.get("uSNCreated")).containsExactly(10002L);

        // the user's expression wins, and one giving nothing leaves the attribute out
        r = transform(ad, ResourceOptions.defaults().generated("User", "uSNCreated", "null"));
        mirror.define(r.classes, r.references, false);
        user = r.classes.stream().filter(c -> c.midPointName.equals("User")).findFirst().orElseThrow();
        assertThat(added(mirror, user, "d").attributes).containsKey("objectSid").doesNotContainKey("uSNCreated");

        // another connector's: nothing is made
        r = transform(ad.replace("com.evolveum.polygon.connector-ldap/", "com.example.connector-db/"));
        mirror.define(r.classes, r.references, false);
        user = r.classes.stream().filter(c -> c.midPointName.equals("User")).findFirst().orElseThrow();
        assertThat(added(mirror, user, "e").attributes).doesNotContainKeys("objectSid", "uSNCreated");
    }

    /** Modification times and the user's updated expressions move when an operation changes the object, only then. */
    @Test
    void whatTheTargetSystemMakesOfAChange() {
        String ldap = SCIM_LIKE.replace("<connectorConfiguration><x/></connectorConfiguration>",
                "<connectorConfiguration><configurationProperties><l:host xmlns:l='http://midpoint.evolveum.com/xml/"
                        + "ns/public/connector/icf-1/bundle/com.evolveum.polygon.connector-ldap/com.evolveum.polygon."
                        + "connector.ldap.LdapConnector'>dc</l:host></configurationProperties>"
                        + "</connectorConfiguration>")
                .replace("<xsd:element name='userName'/>", "<xsd:element name='userName'/>"
                        + "<xsd:element name='mail'/><xsd:element name='createTimestamp' type='xsd:dateTime'/>"
                        + "<xsd:element name='modifyTimestamp' type='xsd:dateTime'/>"
                        + "<xsd:element name='uSNChanged' type='xsd:long'/>");
        MirrorResourceXml r = transform(ldap, ResourceOptions.defaults()
                .updated("User", "version", "values ? ((values[0] as int) + 1).toString() : '1'")
                .updated("User", "mailChanged", "created || 'mail' in changed ? 'yes' : 'no'"));
        MirrorResource mirror = new MirrorResource("ldap");
        mirror.define(r.classes, r.references, false);
        MirrorClass user = r.classes.stream().filter(c -> c.midPointName.equals("User")).findFirst().orElseThrow();

        MirrorObject a = added(mirror, user, "a");
        Object created = a.attributes.get("createTimestamp").get(0);
        assertThat(a.attributes.get("modifyTimestamp")).containsExactly(created);
        assertThat(a.attributes.get("version")).containsExactly("1");
        assertThat(a.attributes.get("uSNChanged")).containsExactly(10001L);

        // an operation that leaves the object as it was is no change
        mirror.changing(user, a, () -> null);
        assertThat(a.attributes.get("version")).containsExactly("1");

        mirror.changing(user, a, () -> a.attributes.put("userName", java.util.List.of("A")));
        assertThat(a.attributes.get("version")).containsExactly("2");
        assertThat(a.attributes.get("mailChanged")).containsExactly("no");
        assertThat(a.attributes.get("uSNChanged")).containsExactly(10002L);
        assertThat(a.attributes.get("createTimestamp")).containsExactly(created);

        // a value the operation writes itself is kept
        mirror.changing(user, a, () -> {
            a.attributes.put("mail", java.util.List.of("a@example.com"));
            return a.attributes.put("version", java.util.List.of("10"));
        });
        assertThat(a.attributes.get("version")).containsExactly("10");
        assertThat(a.attributes.get("mailChanged")).containsExactly("yes");

        assertThatThrownBy(() -> transform(ldap, ResourceOptions.defaults().generated("User", "version", "'1'")
                .updated("User", "version", "'2'"))).hasMessageContaining("it is under generated too");
    }

    /** A reference the directory rewrites or removes itself leaves the holder's times, not the user's expressions. */
    @Test
    void followingAReferenceIsNoModificationOfTheHolder() {
        String ldap = SCIM_LIKE.replace("<connectorConfiguration><x/></connectorConfiguration>",
                "<connectorConfiguration><configurationProperties><l:host xmlns:l='http://midpoint.evolveum.com/xml/"
                        + "ns/public/connector/icf-1/bundle/com.evolveum.polygon.connector-ldap/com.evolveum.polygon."
                        + "connector.ldap.LdapConnector'>dc</l:host></configurationProperties>"
                        + "</connectorConfiguration>")
                .replace("<xsd:element name='displayName'/>", "<xsd:element name='displayName'/>"
                        + "<xsd:element name='uSNChanged' type='xsd:long'/>");
        MirrorResourceXml r = transform(ldap, ResourceOptions.defaults().referentialIntegrity(true)
                .updated("Group", "version", "values ? ((values[0] as int) + 1).toString() : '1'"));
        MirrorResource mirror = new MirrorResource("ldap-refint");
        mirror.define(r.classes, r.references, false);
        MirrorClass user = r.classes.stream().filter(c -> c.midPointName.equals("User")).findFirst().orElseThrow();
        MirrorClass group = r.classes.stream().filter(c -> c.midPointName.equals("Group")).findFirst().orElseThrow();
        MirrorObject member = added(mirror, user, "a");
        MirrorObject g = added(mirror, group, "g");
        mirror.changing(group, g,
                () -> g.attributes.put("members", new java.util.ArrayList<>(java.util.List.of(member.uid))));
        Object usn = g.attributes.get("uSNChanged").get(0);
        assertThat(g.attributes.get("version")).containsExactly("2");

        mirror.delete(user, member.uid);

        assertThat(g.attributes).doesNotContainKey("members");
        assertThat(g.attributes.get("uSNChanged")).containsExactly(usn);
        assertThat(g.attributes.get("version")).containsExactly("3");
    }

    private static java.io.Serializable serialized(java.io.Serializable state) {
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            return (java.io.Serializable) new java.io.ObjectInputStream(
                    new java.io.ByteArrayInputStream(bytes.toByteArray())).readObject();
        } catch (java.io.IOException | ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MirrorObject added(MirrorResource mirror, MirrorClass c, String name) {
        MirrorObject object = new MirrorObject();
        object.name = name;
        mirror.add(c, object);
        return object;
    }

    @Test
    void storedSchema_activeDirectoryStyle() {
        MirrorResourceXml r = transform(HEAD
                + "<schema><definition><xsd:schema>"
                + "<xsd:complexType name='user'><xsd:annotation><xsd:appinfo>"
                + "<ra:identifier>ri:objectGUID</ra:identifier><ra:namingAttribute>ri:distinguishedName</ra:namingAttribute>"
                + "</xsd:appinfo></xsd:annotation><xsd:sequence>"
                + "<xsd:element name='distinguishedName' type='xsd:string'/>"
                + "<xsd:element name='objectGUID' type='xsd:string'><xsd:annotation><xsd:appinfo>"
                + "<a:access>read</a:access></xsd:appinfo></xsd:annotation></xsd:element>"
                + "<xsd:element name='proxyAddresses' type='xsd:string' maxOccurs='unbounded'/>"
                + "<xsd:element name='userAccountControl' type='xsd:int'/>"
                + "<xsd:element name='whenCreated' type='xsd:dateTime'><xsd:annotation><xsd:appinfo>"
                + "<a:access>read</a:access></xsd:appinfo></xsd:annotation></xsd:element>"
                + "</xsd:sequence></xsd:complexType>"
                + "<xsd:complexType name='group'/>"
                + "</xsd:schema></definition></schema>"
                + "<schemaHandling>"
                + "<objectType><kind>account</kind><objectClass>ri:user</objectClass>"
                + "<attribute><ref>ri:distinguishedName</ref></attribute></objectType>"
                + "<objectType><kind>entitlement</kind><objectClass>ri:group</objectClass></objectType>"
                + "</schemaHandling>"
                + "<capabilities><native><cap:activation xmlns:cap='urn:cap'/></native><configured/></capabilities>"
                + "<correlation><path>$shadow/attributes/ri:distinguishedName</path></correlation>"
                + "</resource>");

        MirrorClass user = classes(r).get("user");
        assertThat(user.connIdName).isEqualTo("user");
        assertThat(user.namingAttribute).isEqualTo("distinguishedName");
        assertThat(user.uidAttribute).isEqualTo("objectGUID");
        assertThat(user.attributes).containsOnlyKeys("proxyAddresses", "userAccountControl", "whenCreated");
        assertThat(user.attributes.get("proxyAddresses").multiValued).isTrue();
        assertThat(user.attributes.get("userAccountControl").type).isEqualTo(Integer.class);
        assertThat(user.attributes.get("whenCreated").creatable).isFalse();
        assertThat(user.activation).isTrue();
        assertThat(user.password).isFalse();
        assertThat(r.accountClasses).containsExactly("user");
        assertThat(r.otherClasses).containsExactly("group");
        // only the connector changes; the stored schema and native capabilities are fetched again from the mirror
        assertThat(r.xml)
                .contains("$shadow/attributes/ri:distinguishedName", ">ri:distinguishedName</ref>", "<configured/>")
                .contains("connector-oid", "mirror:instanceId", ">r1<")
                .doesNotContain("real-connector", "<x/>", "<schema>", "<native>");
    }

    @Test
    void storedSchema_matchingRules() {
        String rule = "<xsd:annotation><xsd:appinfo><a:matchingRule xmlns:mr='urn:mr'>mr:%s</a:matchingRule>%s"
                + "</xsd:appinfo></xsd:annotation>";
        MirrorResourceXml r = transform(HEAD
                + "<schema><definition><xsd:schema><xsd:complexType name='group'><xsd:sequence>"
                + "<xsd:element name='dn'>" + String.format(rule, "distinguishedName",
                        "<ra:frameworkAttributeName>__NAME__</ra:frameworkAttributeName>") + "</xsd:element>"
                + "<xsd:element name='entryUUID'>" + String.format(rule, "uuid",
                        "<ra:frameworkAttributeName>__UID__</ra:frameworkAttributeName>") + "</xsd:element>"
                + "<xsd:element name='cn' type='xsd:string'>" + String.format(rule, "stringIgnoreCase", "")
                + "</xsd:element>"
                + "<xsd:element name='code' type='xsd:string'>" + String.format(rule, "polyStringNorm", "")
                + "</xsd:element>"
                + "<xsd:element name='info' type='xsd:string'/>"
                + "</xsd:sequence></xsd:complexType></xsd:schema></definition></schema></resource>");

        MirrorClass group = classes(r).get("group");
        assertThat(group.nameRule).isEqualTo(MatchingRule.DISTINGUISHED_NAME);
        assertThat(group.uidRule).isEqualTo(MatchingRule.UUID);
        assertThat(group.attributes.get("cn").matchingRule).isEqualTo(MatchingRule.STRING_IGNORE_CASE);
        assertThat(group.attributes.get("code").matchingRule).isNull();
        assertThat(group.attributes.get("info").matchingRule).isNull();
        assertThat(r.warnings).anyMatch(w -> w.contains("polyStringNorm"));
    }

    @Test
    void storedSchema_frameworkAttributeNames() {
        MirrorResourceXml r = transform(HEAD
                + "<schema><definition><xsd:schema><xsd:complexType name='person'><xsd:sequence>"
                + "<xsd:element name='login'><xsd:annotation><xsd:appinfo>"
                + "<ra:frameworkAttributeName>__NAME__</ra:frameworkAttributeName></xsd:appinfo></xsd:annotation></xsd:element>"
                + "<xsd:element name='employeeId'><xsd:annotation><xsd:appinfo>"
                + "<ra:frameworkAttributeName>__UID__</ra:frameworkAttributeName></xsd:appinfo></xsd:annotation></xsd:element>"
                + "<xsd:element name='mail'/>"
                + "</xsd:sequence></xsd:complexType></xsd:schema></definition></schema>"
                + "<schemaHandling><objectType><objectClass>ri:person</objectClass>"
                + "<attribute><ref>ri:login</ref></attribute></objectType></schemaHandling></resource>");

        MirrorClass person = classes(r).get("person");
        assertThat(person.namingAttribute).isEqualTo("login");
        assertThat(person.uidAttribute).isEqualTo("employeeId");
        assertThat(person.attributes).containsOnlyKeys("mail");
    }

    @Test
    void storedLegacySchema() {
        MirrorResourceXml r = transform(HEAD
                + "<schema><definition><xsd:schema>"
                + "<xsd:complexType name='AccountObjectClass'><xsd:sequence><xsd:element ref='icfs:name'/>"
                + "<xsd:element name='mail'/></xsd:sequence></xsd:complexType>"
                + "<xsd:complexType name='GroupObjectClass'/><xsd:complexType name='CustomprivilegeObjectClass'/>"
                + "</xsd:schema></definition></schema></resource>");

        Map<String, MirrorClass> classes = classes(r);
        assertThat(classes.get("AccountObjectClass").connIdName).isEqualTo("__ACCOUNT__");
        assertThat(classes.get("AccountObjectClass").namingAttribute).isNull();      // icfs:name
        assertThat(classes.get("AccountObjectClass").uidAttribute).isNull();         // icfs:uid, the name
        assertThat(classes.get("GroupObjectClass").connIdName).isEqualTo("__GROUP__");
        assertThat(classes.get("CustomprivilegeObjectClass").connIdName).isEqualTo("privilege");
    }

    @Test
    void noStoredSchema_csvStyle() {
        MirrorResourceXml r = transform(HEAD + "<schemaHandling><objectType>"
                + "<objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute>"
                + "<attribute><ref>ri:roles</ref><limitations><maxOccurs>unbounded</maxOccurs></limitations></attribute>"
                + "<attribute><ref>mail</ref></attribute>"
                + "<credentials><password><outbound/></password></credentials>"
                + "</objectType></schemaHandling></resource>");

        MirrorClass account = classes(r).get("AccountObjectClass");
        assertThat(account.connIdName).isEqualTo("__ACCOUNT__");
        assertThat(account.namingAttribute).isNull();
        assertThat(account.attributes).containsOnlyKeys("roles", "mail");
        assertThat(account.attributes.get("roles").multiValued).isTrue();
        assertThat(account.attributes.get("mail").multiValued).isFalse();
        assertThat(account.password).isTrue();        // from the credentials mapping
        assertThat(account.activation).isFalse();
    }

    @Test
    void validityDates() {
        // from the native capabilities (as midPoint stores what the real connector has)
        MirrorResourceXml stored = transform(HEAD + "<schemaHandling><objectType>"
                + "<objectClass>ri:AccountObjectClass</objectClass><attribute><ref>icfs:name</ref></attribute>"
                + "</objectType></schemaHandling>"
                + "<capabilities><native><cap:activation xmlns:cap='urn:cap'><cap:status/><cap:validFrom/>"
                + "</cap:activation></native></capabilities></resource>");
        MirrorClass account = classes(stored).get("AccountObjectClass");
        assertThat(account.activation).isTrue();
        assertThat(account.validFrom).isTrue();
        assertThat(account.validTo).isFalse();

        // without them: from the activation mappings of schemaHandling
        MirrorResourceXml mapped = transform(HEAD + "<schemaHandling><objectType>"
                + "<objectClass>ri:AccountObjectClass</objectClass><attribute><ref>icfs:name</ref></attribute>"
                + "<activation><validTo><outbound/></validTo></activation>"
                + "</objectType></schemaHandling></resource>");
        account = classes(mapped).get("AccountObjectClass");
        assertThat(account.activation).isTrue();
        assertThat(account.validFrom).isFalse();
        assertThat(account.validTo).isTrue();

        // an administrative status alone has no dates
        MirrorResourceXml status = transform(HEAD + "<schemaHandling><objectType>"
                + "<objectClass>ri:AccountObjectClass</objectClass><attribute><ref>icfs:name</ref></attribute>"
                + "<activation><administrativeStatus><outbound/></administrativeStatus></activation>"
                + "</objectType></schemaHandling></resource>");
        account = classes(status).get("AccountObjectClass");
        assertThat(account.activation).isTrue();
        assertThat(account.validFrom).isFalse();
        assertThat(account.validTo).isFalse();
    }

    @Test
    void passwordsAreReadAsTheRealConnectorReadsThem() {
        String body = "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute><credentials><password><outbound/></password></credentials>"
                + "</objectType></schemaHandling>";
        String csv = "xmlns:csv='http://midpoint.evolveum.com/xml/ns/public/connector/icf-1/bundle/"
                + "com.evolveum.polygon.connector-csv/com.evolveum.polygon.connector.csv.CsvConnector'";
        String ldap = "xmlns:ldap='http://midpoint.evolveum.com/xml/ns/public/connector/icf-1/bundle/"
                + "com.evolveum.polygon.connector-ldap/com.evolveum.polygon.connector.ldap.LdapConnector'";

        // ConnId's default: not readable
        assertReading(HEAD + body + "</resource>", MirrorClass.PasswordReading.UNREADABLE, false);
        // the CSV connector's password column: readable, returned by default
        assertReading(withConfiguration("<icfc:configurationProperties " + csv + "><csv:uniqueAttribute>login"
                + "</csv:uniqueAttribute><csv:passwordAttribute>password</csv:passwordAttribute>"
                + "</icfc:configurationProperties>") + body + "</resource>", MirrorClass.PasswordReading.READABLE, true);
        // the LDAP connector's strategies: readable and incompleteRead only when asked for; unreadable by default
        assertReading(withConfiguration("<icfc:configurationProperties " + ldap + "><ldap:passwordReadStrategy>"
                + "readable</ldap:passwordReadStrategy></icfc:configurationProperties>") + body + "</resource>",
                MirrorClass.PasswordReading.READABLE, false);
        assertReading(withConfiguration("<icfc:configurationProperties " + ldap + "><ldap:passwordReadStrategy>"
                + "incompleteRead</ldap:passwordReadStrategy></icfc:configurationProperties>") + body + "</resource>",
                MirrorClass.PasswordReading.INCOMPLETE, false);
        assertReading(withConfiguration("<icfc:configurationProperties " + ldap + "><ldap:host>h</ldap:host>"
                + "</icfc:configurationProperties>") + body + "</resource>", MirrorClass.PasswordReading.UNREADABLE,
                false);
        // the native capabilities, if listed, decide (as midPoint stored them from the real connector)
        assertReading(HEAD + body + "<capabilities><native><cap:credentials xmlns:cap='urn:cap'><cap:password>"
                + "<cap:returnedByDefault>false</cap:returnedByDefault><cap:readable>true</cap:readable>"
                + "</cap:password></cap:credentials></native></capabilities></resource>",
                MirrorClass.PasswordReading.READABLE, false);
        assertReading(HEAD + body + "<capabilities><native><cap:credentials xmlns:cap='urn:cap'><cap:password/>"
                + "</cap:credentials></native></capabilities></resource>", MirrorClass.PasswordReading.UNREADABLE,
                false);
        // no password capability: nothing to read
        MirrorResourceXml none = transform(withConfiguration("<icfc:configurationProperties " + csv
                + "><csv:passwordAttribute>password</csv:passwordAttribute></icfc:configurationProperties>")
                + "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute></objectType></schemaHandling></resource>");
        assertThat(classes(none).get("AccountObjectClass").passwordReading)
                .isEqualTo(MirrorClass.PasswordReading.UNREADABLE);
    }

    private static String withConfiguration(String properties) {
        return HEAD.replace("<connectorConfiguration><x/></connectorConfiguration>", "<connectorConfiguration"
                + " xmlns:icfc='http://midpoint.evolveum.com/xml/ns/public/connector/icf-1/connector-schema-3'>"
                + properties + "</connectorConfiguration>");
    }

    private static void assertReading(String xml, MirrorClass.PasswordReading reading, boolean returnedByDefault) {
        MirrorClass account = classes(transform(xml)).get("AccountObjectClass");
        assertThat(account.password).isTrue();
        assertThat(account.passwordReading).as(xml).isEqualTo(reading);
        assertThat(account.passwordReturnedByDefault).as(xml).isEqualTo(returnedByDefault);
    }

    @Test
    void noStoredSchema_associations() {
        MirrorResourceXml r = transform(HEAD + "<schemaHandling>"
                + "<objectType><kind>account</kind><objectClass>ri:user</objectClass>"
                + "<association><ref>ri:group</ref><kind>entitlement</kind><intent>group</intent>"
                + "<direction>subjectToObject</direction><associationAttribute>ri:memberOf</associationAttribute>"
                + "<valueAttribute>ri:dn</valueAttribute></association>"
                + "<association><ref>ri:list</ref><kind>entitlement</kind><intent>list</intent>"
                + "<direction>objectToSubject</direction><associationAttribute>ri:members</associationAttribute>"
                + "<valueAttribute>ri:mail</valueAttribute></association>"
                + "</objectType>"
                + "<objectType><kind>entitlement</kind><intent>group</intent><objectClass>ri:group</objectClass></objectType>"
                + "<objectType><kind>entitlement</kind><intent>list</intent><objectClass>ri:list</objectClass></objectType>"
                + "</schemaHandling></resource>", ResourceOptions.defaults().namingAttribute("ri:dn"));

        Map<String, MirrorClass> classes = classes(r);
        assertThat(classes.get("user").namingAttribute).isEqualTo("dn");
        assertThat(classes.get("user").attributes).containsOnlyKeys("memberOf", "mail");
        assertThat(classes.get("user").attributes.get("memberOf").multiValued).isTrue();
        assertThat(classes.get("group").attributes).isEmpty();                  // dn is the name
        assertThat(classes.get("list").attributes).containsOnlyKeys("members");
        assertThat(classes.get("list").attributes.get("members").multiValued).isTrue();
        assertThat(r.otherClasses).containsExactly("group", "list");
    }

    /**
     * An identifier the target system issues on create (a certificate's serial and validity): the expression gets the
     * name, the other attributes and the tester's clock; a second object gets its own identifier.
     */
    @Test
    void anIdentifierIssuedOnCreate() {
        MirrorResourceXml r = transform(HEAD
                + "<schema><definition><xsd:schema><xsd:complexType name='cert'><xsd:sequence>"
                + "<xsd:element name='certName'/><xsd:element name='certId'/><xsd:element name='days'/>"
                + "</xsd:sequence></xsd:complexType></xsd:schema></definition></schema></resource>",
                ResourceOptions.defaults().namingAttribute("certName").identifier("certId",
                        "name + '/' + attributes.days[0] + '/' + (now.toEpochMilli() > 0)"));
        MirrorClass cert = classes(r).get("cert");
        assertThat(cert.uidAttribute).isEqualTo("certId");

        MirrorResource store = new MirrorResource("issued");
        store.define(java.util.List.of(cert), java.util.List.of(), false);
        MirrorObject object = new MirrorObject();
        object.name = "t1/alice";
        object.attributes.put("days", java.util.List.of("214"));

        assertThat(store.add(cert, object)).isEqualTo("t1/alice/214/true");
        assertThat(store.findByUid(cert, "t1/alice/214/true").name).isEqualTo("t1/alice");
        MirrorObject failing = new MirrorObject();
        failing.name = "t1/bob";
        assertThatThrownBy(() -> store.add(cert, failing))
                .hasMessageContaining("The identifier expression of cert failed for t1/bob");
    }

    @Test
    void optionsOverrideTheStoredSchema() {
        MirrorResourceXml r = transform(HEAD
                + "<schema><definition><xsd:schema><xsd:complexType name='person'><xsd:sequence>"
                + "<xsd:element name='login'/><xsd:element name='employeeId'/>"
                + "</xsd:sequence></xsd:complexType></xsd:schema></definition></schema></resource>",
                ResourceOptions.defaults().namingAttribute("login").identifier("employeeId"));

        MirrorClass person = classes(r).get("person");
        assertThat(person.namingAttribute).isEqualTo("login");
        assertThat(person.uidAttribute).isEqualTo("employeeId");
        assertThat(person.attributes).isEmpty();
    }

    @Test
    void noGuessingWithoutStoredSchema() {
        // a hand-written definition naming accounts by ri:dn: nothing assumes that dn is the naming attribute
        assertThatThrownBy(() -> transform(HEAD + "<schemaHandling><objectType><objectClass>ri:inetOrgPerson</objectClass>"
                + "<attribute><ref>ri:dn</ref></attribute></objectType></schemaHandling></resource>"))
                .hasMessageContaining("cannot tell which attribute names accounts")
                .hasMessageContaining("ResourceOptions.defaults().namingAttribute");
    }

    static final String SCIM_LIKE = HEAD
            + "<schema><definition><xsd:schema>"
            + "<xsd:complexType name='User'><xsd:annotation><xsd:appinfo><ra:identifier>ri:id</ra:identifier>"
            + "<ra:namingAttribute>ri:userName</ra:namingAttribute></xsd:appinfo></xsd:annotation><xsd:sequence>"
            + "<xsd:element name='userName'/><xsd:element name='id'/>"
            + "<xsd:element name='groups' maxOccurs='unbounded'/></xsd:sequence></xsd:complexType>"
            + "<xsd:complexType name='Group'><xsd:annotation><xsd:appinfo><ra:identifier>ri:id</ra:identifier>"
            + "<ra:namingAttribute>ri:displayName</ra:namingAttribute></xsd:appinfo></xsd:annotation><xsd:sequence>"
            + "<xsd:element name='displayName'/><xsd:element name='id'/>"
            + "<xsd:element name='members' maxOccurs='unbounded'/></xsd:sequence></xsd:complexType>"
            + "</xsd:schema></definition></schema>"
            + "<schemaHandling>"
            + "<objectType><kind>account</kind><objectClass>ri:User</objectClass>"
            + "<association><ref>ri:group</ref><kind>entitlement</kind>"
            + "<associationAttribute>ri:members</associationAttribute><valueAttribute>ri:id</valueAttribute>"
            + "</association></objectType>"
            + "<objectType><kind>entitlement</kind><objectClass>ri:Group</objectClass></objectType>"
            + "</schemaHandling></resource>";

    @Test
    void anAssociationTheResourceKeepsValidIsKeptWithoutAnOption() {
        String declared = SCIM_LIKE.replace("</valueAttribute>",
                "</valueAttribute><explicitReferentialIntegrity>false</explicitReferentialIntegrity>");
        assertThat(declared).isNotEqualTo(SCIM_LIKE);

        assertThat(transform(declared).references).allMatch(link -> link.keptValid);
        assertThat(transform(declared, ResourceOptions.defaults().referentialIntegrity(false)).references)
                .noneMatch(link -> link.keptValid);
        // midPoint reads the element only where the other object holds the reference
        String subjectHolds = declared.replace("<associationAttribute>",
                "<direction>subjectToObject</direction><associationAttribute>")
                .replace("ri:id</valueAttribute>", "icfs:name</valueAttribute>");
        assertThat(transform(subjectHolds).references).noneMatch(link -> link.keptValid);
    }

    /** 4.9 and later: a simulated reference type says it too. */
    @Test
    void aReferenceTypeTheResourceKeepsValidIsKept() {
        String type = "<capabilities><configured><references><type>"
                + "<explicitReferentialIntegrity>false</explicitReferentialIntegrity>"
                + "<subject><delineation><objectClass>ri:User</objectClass></delineation>"
                + "<primaryBindingAttributeRef>ri:id</primaryBindingAttributeRef></subject>"
                + "<object><delineation><objectClass>ri:Group</objectClass></delineation>"
                + "<primaryBindingAttributeRef>ri:members</primaryBindingAttributeRef></object>"
                + "</type></references></configured></capabilities></resource>";
        String xml = SCIM_LIKE.replaceAll("<association>.*</association>", "").replace("</resource>", type);

        assertThat(transform(xml).references).singleElement().satisfies(link -> assertThat(link.keptValid).isTrue());
    }

    @Test
    void computedAttributeAndIntegrityFollowTheAssociation() {
        MirrorResourceXml r = transform(SCIM_LIKE,
                ResourceOptions.defaults().computed("groups", "Group", "members").referentialIntegrity());

        MirrorClass user = classes(r).get("User");
        assertThat(user.computed).containsOnlyKeys("groups");
        assertThat(user.computed.get("groups").holderClass).isEqualTo("Group");
        assertThat(user.computed.get("groups").byUid).isTrue();              // members hold ids
        assertThat(user.attributes.get("groups").creatable).isFalse();
        assertThat(r.references).allMatch(link -> link.keptValid);
        assertThat(r.references).hasSize(1);
        assertThat(r.references.get(0).holderAttribute).isEqualTo("members");
        assertThat(r.references.get(0).valueClass).isEqualTo("User");
    }

    @Test
    void noReferentialIntegrityOrCaseInsensitiveNamesUnlessAskedOrDeclared() {
        MirrorResourceXml r = transform(SCIM_LIKE);
        assertThat(r.references).hasSize(1);
        assertThat(r.references).noneMatch(link -> link.keptValid);
        assertThat(r.caseInsensitiveNames).isFalse();
        assertThat(transform(SCIM_LIKE, ResourceOptions.defaults().caseInsensitiveNames()).caseInsensitiveNames)
                .isTrue();
    }

    @Test
    void frameworkSettingsOfTheConfigurationStay() {
        String icfc = "http://midpoint.evolveum.com/xml/ns/public/connector/icf-1/connector-schema-3";
        MirrorResourceXml r = transform(HEAD.replace("<connectorConfiguration><x/></connectorConfiguration>",
                "<connectorConfiguration xmlns:icfc='" + icfc + "'>"
                        + "<icfc:configurationProperties><host>ldap.example.com</host></icfc:configurationProperties>"
                        + "<icfc:resultsHandlerConfiguration><icfc:enableFilteredResultsHandler>false"
                        + "</icfc:enableFilteredResultsHandler></icfc:resultsHandlerConfiguration>"
                        + "<icfc:timeouts><icfc:search>5000</icfc:search></icfc:timeouts>"
                        + "</connectorConfiguration>")
                + "<schemaHandling><objectType><kind>account</kind><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute></objectType></schemaHandling></resource>");

        assertThat(r.xml).contains("mirror:instanceId", "enableFilteredResultsHandler>false<", "search>5000<")
                .doesNotContain("ldap.example.com");
    }

    @Test
    void computedAttributeNeedsAnAssociation() {
        assertThatThrownBy(() -> transform(SCIM_LIKE, ResourceOptions.defaults().computed("groups", "Group", "owners")))
                .hasMessageContaining("no association")
                .hasMessageContaining("Group.owners");
    }

    private static Map<String, MirrorClass> classes(MirrorResourceXml r) {
        return r.classes.stream().collect(Collectors.toMap(c -> c.midPointName, Function.identity()));
    }

    /** As midPoint exports objects: {@code <object xsi:type="c:ResourceType">}. */
    @Test
    void anObjectOfTheResourceType() {
        MirrorResourceXml r = transform(HEAD.replace("<resource oid='r1'", "<object oid='r1'"
                + " xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance' xsi:type='ResourceType'")
                + "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute><attribute><ref>ri:mail</ref></attribute>"
                + "</objectType></schemaHandling></object>");

        assertThat(classes(r).get("AccountObjectClass").attributes).containsOnlyKeys("mail");
    }

    /** A schema of generation constraints only is not a stored schema: the classes come from schemaHandling. */
    @Test
    void generationConstraintsAreNoStoredSchema() {
        MirrorResourceXml r = transform(HEAD
                + "<schema><generationConstraints><generateObjectClass>ri:AccountObjectClass</generateObjectClass>"
                + "</generationConstraints></schema>"
                + "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute><attribute><ref>ri:mail</ref></attribute>"
                + "</objectType></schemaHandling></resource>");

        assertThat(classes(r).get("AccountObjectClass").attributes).containsOnlyKeys("mail");
    }

    /**
     * A resource deployed without its stored schema (midPoint fetches it from the real connector) takes the schema of an
     * export from a midPoint connected to it: its classes, multiplicities, naming attribute and identifier.
     */
    @Test
    void theStoredSchemaOfAnExport(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        java.nio.file.Path export = tmp.resolve("resource-exported.xml");
        java.nio.file.Files.writeString(export, HEAD.replace("<resource ", "<object xsi:type='c:ResourceType' "
                + "xmlns:c='http://midpoint.evolveum.com/xml/ns/public/common/common-3' "
                + "xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance' ")
                + "<schema><definition><xsd:schema>"
                + "<xsd:complexType name='inetOrgPerson'><xsd:annotation><xsd:appinfo>"
                + "<ra:identifier>ri:entryUUID</ra:identifier><ra:namingAttribute>ri:dn</ra:namingAttribute>"
                + "</xsd:appinfo></xsd:annotation><xsd:sequence>"
                + "<xsd:element name='dn' type='xsd:string'/><xsd:element name='entryUUID' type='xsd:string'/>"
                + "<xsd:element name='cn' type='xsd:string' maxOccurs='unbounded'/>"
                + "<xsd:element name='employeeNumber' type='xsd:string'/>"
                + "</xsd:sequence></xsd:complexType></xsd:schema></definition></schema></object>");
        String deployed = HEAD + "<schema><generationConstraints><generateObjectClass>ri:inetOrgPerson"
                + "</generateObjectClass></generationConstraints></schema><schemaHandling><objectType>"
                + "<kind>account</kind><objectClass>ri:inetOrgPerson</objectClass><attribute><ref>ri:cn</ref>"
                + "</attribute></objectType></schemaHandling></resource>";

        MirrorClass person = classes(transform(deployed, ResourceOptions.defaults().schema(export))).get("inetOrgPerson");
        assertThat(person.namingAttribute).isEqualTo("dn");
        assertThat(person.uidAttribute).isEqualTo("entryUUID");
        assertThat(person.attributes).containsOnlyKeys("cn", "employeeNumber");
        assertThat(person.attributes.get("cn").multiValued).isTrue();
        assertThat(person.attributes.get("employeeNumber").multiValued).isFalse();
        // the <schema> element copied out of the export as it is: the usual prefixes are declared for it
        String text = java.nio.file.Files.readString(export);
        java.nio.file.Path element = tmp.resolve("schema.xml");
        java.nio.file.Files.writeString(element, text.substring(text.indexOf("<schema>"), text.indexOf("</object>")));
        assertThat(classes(transform(deployed, ResourceOptions.defaults().schema(element))).get("inetOrgPerson")
                .attributes.get("cn").multiValued).isTrue();
        // without the export: schemaHandling only, which does not say what names the objects
        assertThatThrownBy(() -> transform(deployed)).hasMessageContaining("cannot tell which attribute names accounts");
    }

    /** An association's shortcut attribute (LDAP's memberOf) is on the members' class, computed from the holder's. */
    @Test
    void theShortcutAttributeOfAnAssociation() {
        MirrorResourceXml r = transform(HEAD + "<schemaHandling>"
                + "<objectType><kind>entitlement</kind><intent>group</intent><objectClass>ri:groupOfNames</objectClass>"
                + "<attribute><ref>ri:member</ref></attribute></objectType>"
                + "<objectType><kind>account</kind><objectClass>ri:inetOrgPerson</objectClass>"
                + "<association><ref>ri:group</ref><kind>entitlement</kind><intent>group</intent>"
                + "<direction>objectToSubject</direction><associationAttribute>ri:member</associationAttribute>"
                + "<valueAttribute>ri:dn</valueAttribute>"
                + "<shortcutAssociationAttribute>ri:memberOf</shortcutAssociationAttribute>"
                + "<shortcutValueAttribute>icfs:name</shortcutValueAttribute></association></objectType>"
                + "</schemaHandling></resource>", ResourceOptions.defaults().namingAttribute("dn"));

        assertThat(classes(r).get("inetOrgPerson").computed).containsKey("memberOf");
        assertThat(classes(r).get("groupOfNames").computed).doesNotContainKey("memberOf");
    }

    /** An attribute only a script reads: schemaHandling does not name it, the options add it. */
    @Test
    void attributesSchemaHandlingDoesNotName() {
        String body = HEAD + "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute><attribute><ref>ri:mail</ref></attribute>"
                + "</objectType></schemaHandling></resource>";

        MirrorResourceXml r = transform(body, ResourceOptions.defaults().attribute("AccountObjectClass", "category"));
        assertThat(classes(r).get("AccountObjectClass").attributes).containsOnlyKeys("mail", "category");
        assertThatThrownBy(() -> transform(body, ResourceOptions.defaults().attribute("person", "category")))
                .hasMessageContaining("no object class person");
    }

    /** An attribute multi-valued on the real resource: schemaHandling names it without maxOccurs, the options say so. */
    @Test
    void attributesMultiValuedOnTheRealResource() {
        String body = HEAD + "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute><attribute><ref>ri:parameters</ref></attribute>"
                + "</objectType></schemaHandling></resource>";

        assertThat(classes(transform(body, ResourceOptions.defaults())).get("AccountObjectClass").attributes
                .get("parameters").multiValued).isFalse();
        MirrorResourceXml r = transform(body, ResourceOptions.defaults().multiValued("AccountObjectClass", "parameters")
                .multiValued("AccountObjectClass", "tags"));
        assertThat(classes(r).get("AccountObjectClass").attributes.get("parameters").multiValued).isTrue();
        assertThat(classes(r).get("AccountObjectClass").attributes.get("tags").multiValued).isTrue();
        assertThatThrownBy(() -> transform(body, ResourceOptions.defaults().multiValued("person", "parameters")))
                .hasMessageContaining("no object class person");
        MirrorResourceXml keyed = transform(body, ResourceOptions.defaults().keyedValues("AccountObjectClass",
                "parameters", "="));
        assertThat(classes(keyed).get("AccountObjectClass").attributes.get("parameters").multiValued).isTrue();
        assertThat(classes(keyed).get("AccountObjectClass").attributes.get("parameters").keySeparator).isEqualTo("=");
    }

    /**
     * {@code icfs:uid}: ConnId's identifier without a native name, which the target system issues apart from the name;
     * a class with an identifier of its own keeps it.
     */
    @Test
    void anIdentifierWithoutANativeName() {
        String body = HEAD + "<schemaHandling><objectType><objectClass>ri:AccountObjectClass</objectClass>"
                + "<attribute><ref>icfs:name</ref></attribute><attribute><ref>ri:mail</ref></attribute>"
                + "</objectType></schemaHandling></resource>";

        assertThat(classes(transform(body)).get("AccountObjectClass").generatedUid()).isFalse();
        MirrorClass generated = classes(transform(body, ResourceOptions.defaults().identifier("icfs:uid")))
                .get("AccountObjectClass");
        assertThat(generated.generatedUid()).isTrue();
        assertThat(generated.uidAttribute).isNull();
        assertThat(generated.attributes).containsOnlyKeys("mail");
        assertThat(classes(transform(body, ResourceOptions.defaults().identifier("icfs:uid", "'id-' + name")))
                .get("AccountObjectClass").uidValue).isEqualTo("'id-' + name");
        assertThatThrownBy(() -> ResourceOptions.defaults().identifier("icfs:name"))
                .hasMessageContaining("a ri: attribute, or icfs:uid");
    }

    /** Classes named by different attributes: each its own, over the resource's. */
    @Test
    void namingAttributesByObjectClass() {
        MirrorResourceXml r = transform(HEAD + "<schemaHandling>"
                + "<objectType><kind>account</kind><objectClass>ri:User</objectClass>"
                + "<attribute><ref>ri:userName</ref></attribute><attribute><ref>ri:mail</ref></attribute></objectType>"
                + "<objectType><kind>entitlement</kind><objectClass>ri:Group</objectClass>"
                + "<attribute><ref>ri:displayName</ref></attribute><attribute><ref>ri:userName</ref></attribute>"
                + "</objectType></schemaHandling></resource>",
                ResourceOptions.defaults().namingAttribute("userName").namingAttribute("Group", "displayName"));

        assertThat(classes(r).get("User").namingAttribute).isEqualTo("userName");
        assertThat(classes(r).get("User").attributes).containsOnlyKeys("mail");
        assertThat(classes(r).get("Group").namingAttribute).isEqualTo("displayName");
        assertThat(classes(r).get("Group").attributes).containsOnlyKeys("userName");
    }

    /**
     * A simulated status whose attribute the stored schema does not declare, on a resource with the native activation
     * capability: midPoint does not simulate the status but writes the native one, so the mirror reads and writes its
     * native status, and the transform says so.
     */
    @Test
    void anUndeclaredSimulatedStatusAttributeWithTheNativeCapability() {
        MirrorResourceXml r = transform(simulatedStatus("r-undeclared-native", "", NATIVE_ACTIVATION));

        assertThat(r.warnings).hasSize(1);
        assertThat(r.warnings.get(0)).contains("resource R", "ri:locked",
                "is not declared in the stored schema (account classes [person])",
                "midPoint does not simulate the status of those accounts but writes their native status, which the"
                        + " tester reads")
                .doesNotContain("fails");
        MirrorTargetImpl target = MirrorTargetImpl.create(r);
        target.addAccount("bob", Map.of());
        assertThat(target.enabled("bob")).isTrue();
        target.setEnabled("bob", false);
        assertThat(target.enabled("bob")).isFalse();
        target.setEnabled("bob", true);
        assertThat(target.enabled("bob")).isTrue();
    }

    /** The same with an empty enable value: the native status, not "no attribute: enabled". */
    @Test
    void anUndeclaredSimulatedStatusAttributeWithAnEmptyEnableValue() {
        MirrorResourceXml r = transform(simulatedStatus("r-undeclared-empty", "", NATIVE_ACTIVATION)
                .replace("<cap:enableValue>false</cap:enableValue>", "<cap:enableValue></cap:enableValue>"));

        assertThat(r.warnings).hasSize(1);
        MirrorTargetImpl target = MirrorTargetImpl.create(r);
        target.addAccount("bob", Map.of());
        target.setEnabled("bob", false);
        assertThat(target.enabled("bob")).isFalse();
    }

    /** Without the native activation capability there is no status to read: the read names why. */
    @Test
    void anUndeclaredSimulatedStatusAttributeWithoutTheNativeCapability() {
        MirrorResourceXml r = transform(simulatedStatus("r-undeclared", "", ""));

        assertThat(r.warnings).hasSize(1);
        assertThat(r.warnings.get(0)).contains("is not declared in the stored schema (account classes [person])",
                "the resource has no native activation capability, so reading the status fails");
        MirrorTargetImpl target = MirrorTargetImpl.create(r);
        target.addAccount("bob", Map.of());
        String why = "the simulated status attribute ri:locked is not in the stored schema and the resource has no"
                + " native activation capability";
        assertThatThrownBy(() -> target.enabled("bob"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(why);
        assertThatThrownBy(() -> target.setEnabled("bob", false))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(why);
    }

    /**
     * Two account classes, one declaring the attribute, one not, and one the stored schema does not have: the mirror
     * reads the status in person, which declares it, so through the attribute.
     */
    @Test
    void aSimulatedStatusAttributeSomeAccountClassesDoNotDeclare() {
        MirrorResourceXml r = transform(HEAD.replace("'r1'", "'r-some-classes'")
                + "<schema><definition><xsd:schema>"
                + personClass("person", "<xsd:element name='locked' type='xsd:string'/>")
                + personClass("contractor", "")
                + "</xsd:schema></definition></schema><schemaHandling>"
                + accountType("default", "person") + accountType("contractor", "contractor")
                + accountType("external", "external")
                + "</schemaHandling>" + with(NATIVE_ACTIVATION) + "</resource>");

        assertThat(r.warnings).hasSize(1);
        assertThat(r.warnings.get(0))
                .contains("is not declared in the stored schema (account classes [contractor])",
                        "the class is not in the stored schema (account classes [external]): midPoint cannot use"
                                + " those object types")
                .doesNotContain("the tester reads", "fails");
        assertThat(r.simulatedActivation.undeclared).isFalse();
        assertThatThrownBy(() -> statusOfAnAccount(r))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Account bob has no locked (simulated activation status)");
    }

    /**
     * An account class the stored schema does not have: midPoint cannot use its object type (an unknown object class),
     * so it writes no status there, and the transform says that instead of the native status.
     */
    @Test
    void aSimulatedStatusOfAnAccountClassNotInTheStoredSchema() {
        MirrorResourceXml r = transform(HEAD.replace("'r1'", "'r-no-class'")
                + "<schema><definition><xsd:schema>" + personClass("person", "")
                + "</xsd:schema></definition></schema><schemaHandling>" + accountType("default", "external")
                + "</schemaHandling>" + SIMULATED_STATUS + "</resource>");

        assertThat(r.warnings).hasSize(1);
        assertThat(r.warnings.get(0))
                .contains("ri:locked (capabilities/configured/activation/status): the class is not in the stored"
                        + " schema (account classes [external]): midPoint cannot use those object types, their object"
                        + " class is unknown")
                .doesNotContain("is not declared", "native status", "partial error");
        assertThat(r.simulatedActivation.undeclared).isFalse();
    }

    /** Declared: the status is the attribute, with or without the native capability. */
    @Test
    void aSimulatedStatusAttributeInTheStoredSchema() {
        for (String nativeCapabilities : new String[] { "", NATIVE_ACTIVATION }) {
            MirrorResourceXml r = transform(simulatedStatus("r-declared" + nativeCapabilities.length(),
                    "<xsd:element name='locked' type='xsd:string'/>", nativeCapabilities));

            assertThat(r.warnings).isEmpty();
            MirrorTargetImpl target = MirrorTargetImpl.create(r);
            target.addAccount("bob", Map.of());
            assertThatThrownBy(() -> target.enabled("bob"))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("Account bob has no locked (simulated activation status)");
            target.setEnabled("bob", false);
            assertThat(target.attributeValues("bob", "locked")).containsExactly("true");
            assertThat(target.enabled("bob")).isFalse();
        }
    }

    @Test
    void aSimulatedStatusWithoutStoredSchema() {
        MirrorResourceXml r = transform(HEAD.replace("'r1'", "'r-no-schema'") + "<schemaHandling><objectType>"
                + "<kind>account</kind><objectClass>ri:person</objectClass><attribute><ref>ri:login</ref></attribute>"
                + "</objectType></schemaHandling>" + SIMULATED_STATUS + "</resource>",
                ResourceOptions.defaults().namingAttribute("login"));

        assertThat(r.warnings).isEmpty();
        assertThat(classes(r).get("person").attributes).containsKey("locked");
    }

    /** The native activation capability (status), in the capabilities of {@link #SIMULATED_STATUS} ({@link #with}). */
    private static final String NATIVE_ACTIVATION = "<native>"
            + "<cap:activation xmlns:cap='http://midpoint.evolveum.com/xml/ns/public/resource/capabilities-3'>"
            + "<cap:status/></cap:activation></native>";

    /** {@link #SIMULATED_STATUS} with these native capabilities. */
    private static String with(String nativeCapabilities) {
        return SIMULATED_STATUS.replace("<capabilities>", "<capabilities>" + nativeCapabilities);
    }

    /** {@code ri:locked}: enabled when false, disabled when true. */
    private static final String SIMULATED_STATUS = "<capabilities><configured>"
            + "<cap:activation xmlns:cap='http://midpoint.evolveum.com/xml/ns/public/resource/capabilities-3'>"
            + "<cap:status><cap:attribute>ri:locked</cap:attribute><cap:enableValue>false</cap:enableValue>"
            + "<cap:disableValue>true</cap:disableValue></cap:status></cap:activation></configured></capabilities>";

    /**
     * A resource with a stored schema of the account class person (with these elements), these native capabilities
     * ("" or {@link #NATIVE_ACTIVATION}) and the simulated status.
     */
    private static String simulatedStatus(String oid, String elements, String nativeCapabilities) {
        return HEAD.replace("'r1'", "'" + oid + "'")
                + "<schema><definition><xsd:schema>" + personClass("person", elements)
                + "</xsd:schema></definition></schema>"
                + "<schemaHandling>" + accountType("default", "person") + "</schemaHandling>"
                + with(nativeCapabilities) + "</resource>";
    }

    /** A class of the stored schema named by login, with these elements. */
    private static String personClass(String name, String elements) {
        return "<xsd:complexType name='" + name + "'><xsd:annotation><xsd:appinfo>"
                + "<ra:namingAttribute>ri:login</ra:namingAttribute></xsd:appinfo></xsd:annotation><xsd:sequence>"
                + "<xsd:element name='login' type='xsd:string'/>" + elements + "</xsd:sequence></xsd:complexType>";
    }

    private static String accountType(String intent, String objectClass) {
        return "<objectType><kind>account</kind><intent>" + intent + "</intent><objectClass>ri:" + objectClass
                + "</objectClass><attribute><ref>ri:login</ref></attribute></objectType>";
    }

    /** The status of an account without the attribute, on the resource's mirror. */
    private static boolean statusOfAnAccount(MirrorResourceXml r) {
        MirrorTargetImpl target = MirrorTargetImpl.create(r);
        target.addAccount("bob", Map.of());
        return target.enabled("bob");
    }

    @Test
    void theMirrorIsMadeFromTheEffectiveDefinitionAndOnlyTheDefinitionItselfIsRewritten() {
        String effective = HEAD + "<schema><definition><xsd:schema><xsd:complexType name='person'>"
                + "<xsd:annotation><xsd:appinfo><ra:namingAttribute>ri:login</ra:namingAttribute></xsd:appinfo>"
                + "</xsd:annotation><xsd:sequence><xsd:element name='login'/></xsd:sequence></xsd:complexType>"
                + "</xsd:schema></definition></schema>"
                + "<schemaHandling><objectType><objectClass>ri:person</objectClass></objectType></schemaHandling>"
                + "<capabilities><native><cap:password xmlns:cap='urn:cap'/></native></capabilities></resource>";

        MirrorResourceXml r = MirrorResourceXml.transform(HEAD + "</resource>", effective, "connector-oid",
                ResourceOptions.defaults());

        assertThat(r.accountClasses).containsExactly("person");
        assertThat(classes(r).get("person").password).isTrue();
        assertThat(r.xml).contains("mirror:instanceId").doesNotContain("person", "complexType", "urn:cap");
    }

    @Test
    void anAncestorOfSuperMissingOrInACycle() {
        ResourceInheritance inheritance = new ResourceInheritance(Map.of());
        java.util.List<String> warnings = new java.util.ArrayList<>();
        inheritance.chain(element(resource("c", "<super><resourceRef oid='gone'/></super>")), warnings);
        assertThat(warnings).singleElement().asString().contains("gone", "not in the config directories");

        inheritance.add(element(resource("a", "<super><resourceRef oid='b'/></super>")));
        inheritance.add(element(resource("b", "<super><resourceRef oid='a'/></super>")));
        assertThatThrownBy(() -> inheritance.chain(
                element(resource("a", "<super><resourceRef oid='b'/></super>")), warnings))
                .hasMessageContaining("refers back");
    }

    private static String resource(String oid, String content) {
        return HEAD.replace("oid='r1'", "oid='" + oid + "'") + content + "</resource>";
    }

    private static org.w3c.dom.Element element(String xml) {
        return Xml.parse(xml).getDocumentElement();
    }

    private static MirrorResourceXml transform(String xml) {
        return transform(xml, ResourceOptions.defaults());
    }

    private static MirrorResourceXml transform(String xml, ResourceOptions options) {
        return MirrorResourceXml.transform(xml, "connector-oid", options);
    }

    @Test
    void aWrittenClassWhoseNamingAttributeNothingNamesIsWarnedAbout() {
        MirrorResourceXml r = transform(HEAD
                + "<schemaHandling>"
                + "<objectType><kind>account</kind><objectClass>ri:user</objectClass>"
                + "<attribute><ref>ri:uid</ref><outbound/></attribute></objectType>"
                + "<objectType><kind>entitlement</kind><objectClass>ri:group</objectClass>"
                + "<attribute><ref>ri:cn</ref><outbound/></attribute></objectType>"
                + "</schemaHandling></resource>", ResourceOptions.defaults().namingAttribute("uid"));

        assertThat(r.warnings).singleElement().asString().contains("resource R", "ri:group", "ri:uid", "by class");
    }

    @Test
    void aClassOnlyReadNeedsNoNamingAttribute() {
        MirrorResourceXml r = transform(HEAD
                + "<schemaHandling>"
                + "<objectType><kind>account</kind><objectClass>ri:user</objectClass>"
                + "<attribute><ref>ri:uid</ref><outbound/></attribute></objectType>"
                + "<objectType><kind>entitlement</kind><objectClass>ri:group</objectClass>"
                + "<attribute><ref>ri:cn</ref><inbound/></attribute></objectType>"
                + "</schemaHandling></resource>", ResourceOptions.defaults().namingAttribute("uid"));

        assertThat(r.warnings).isEmpty();
    }
}
