package com.github.wadahiro.midpoint.tester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.evolveum.midpoint.xml.ns._public.common.common_3.ShadowType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;

import com.github.wadahiro.midpoint.configtester.MidPointConfigTest;
import com.github.wadahiro.midpoint.configtester.MidPointConfigTester;

/**
 * Memberships as the target system keeps them (mirror options): a computed back-reference (LDAP {@code memberOf},
 * SCIM {@code groups}) and referential integrity, for references by name (LDAP DNs) and by identifier (SCIM ids), and
 * DNs that match regardless of case. Each method imports its resource with the options it needs.
 */
@MidPointConfigTest(Fixtures.BARE)
class MembershipTest {

    static final File DIR = Fixtures.dir("provisioning");
    static final String STAFF_ROLE = "10000000-0000-0000-0000-00000000c002";
    static final String STAFF = "cn=staff,ou=groups,dc=example,dc=com";
    static final String JDOE = "uid=jdoe,ou=people,dc=example,dc=com";
    static final String JOHN = "uid=john,ou=people,dc=example,dc=com";
    static final String SCIM = "10000000-0000-0000-0000-00000000a003";
    static final String SCIM_STAFF_ROLE = "10000000-0000-0000-0000-00000000c003";

    static final ResourceOptions LDAP_SERVER = ResourceOptions.defaults()
            .computed("memberOf", "groupOfNames", "member")
            .referentialIntegrity();
    static final ResourceOptions SCIM_SERVICE = ResourceOptions.defaults()
            .computed("groups", "Group", "members")
            .referentialIntegrity();

    @Test
    void ldapMemberOfIsComputedAndSeenByMidPoint(MidPointConfigTester t) throws Exception {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, LDAP_SERVER);

        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(JDOE);       // written by midPoint
        assertThat(ldap.attributeValues(JDOE, "memberOf")).containsExactly(STAFF); // computed by the "server"
        String shadowOid = mp.user("jdoe").getLinkRef().get(0).getOid();
        // read through the model, which fetches the account (the repository keeps only some attributes)
        String shadow = mp.prismContext().xmlSerializer().serialize(
                mp.actor("administrator").get(ShadowType.class, shadowOid).value().asPrismObject());
        assertThat(shadow).contains("memberOf").contains(STAFF);
        assertThatThrownBy(() -> ldap.modifyAccount(JDOE, "memberOf", STAFF)).hasMessageContaining("computed");
    }

    @Test
    void ldapRenameAndDeleteKeepMembersValid(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, LDAP_SERVER);
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        ldap.renameAccount(JDOE, JOHN);                     // e.g. renamed by an LDAP administrator
        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(JOHN);
        assertThat(ldap.attributeValues(JOHN, "memberOf")).containsExactly(STAFF);

        mp.modify(UserType.class, "jdoe", UserType.F_NAME, "jsmith");   // midPoint renames it through its dn mapping
        String jsmith = "uid=jsmith,ou=people,dc=example,dc=com";
        assertThat(ldap.accountNames()).containsExactly(jsmith);
        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(jsmith);

        ldap.deleteAccount(jsmith);
        assertThat(ldap.groupValues(STAFF, "member")).isEmpty();
    }

    @Test
    void withoutReferentialIntegrityMembersGoStale(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, ResourceOptions.defaults());
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        ldap.renameAccount(JDOE, JOHN);

        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(JDOE);
    }

    /** The definition says nothing: midPoint keeps the members valid itself, as against a server that does not. */
    @Test
    void midPointKeepsMembersOfItsOwnRenamesValid(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, ResourceOptions.defaults());
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        mp.modify(UserType.class, "jdoe", UserType.F_NAME, "jsmith");
        String jsmith = "uid=jsmith,ou=people,dc=example,dc=com";

        assertThat(ldap.accountNames()).containsExactly(jsmith);
        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(jsmith);
    }

    /**
     * The definition says the server keeps members valid ({@code explicitReferentialIntegrity=false}, as for Active
     * Directory), so midPoint leaves them alone: the target system keeps them, without a mirror option.
     */
    @Test
    void membersOfAServerSideIntegrityAssociationStayValid(MidPointConfigTester t) throws Exception {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, serverKeepsMembers(mp), ResourceOptions.defaults());
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        mp.modify(UserType.class, "jdoe", UserType.F_NAME, "jsmith");
        String jsmith = "uid=jsmith,ou=people,dc=example,dc=com";
        assertThat(ldap.accountNames()).containsExactly(jsmith);
        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(jsmith);

        ldap.deleteAccount(jsmith);
        assertThat(ldap.groupValues(STAFF, "member")).isEmpty();
    }

    /** Asked for stale values, the target system leaves them, whatever the definition says. */
    @Test
    void referentialIntegrityTurnedOffLeavesMembersStale(MidPointConfigTester t) throws Exception {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, serverKeepsMembers(mp),
                ResourceOptions.defaults().referentialIntegrity(false));
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        ldap.renameAccount(JDOE, JOHN);

        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(JDOE);
    }

    /** resource-ldap.xml, its association declaring that the server keeps the members valid. */
    private static File serverKeepsMembers(MidPoint mp) throws Exception {
        String xml = Files.readString(Fixtures.of(mp, new File(DIR, "resource-ldap.xml")).toPath());
        String changed = xml.replace("</valueAttribute>", "</valueAttribute>"
                + "<explicitReferentialIntegrity>false</explicitReferentialIntegrity>");
        assertThat(changed).isNotEqualTo(xml);
        File copy = File.createTempFile("resource-ldap-server-integrity", ".xml");
        copy.deleteOnExit();
        Files.writeString(copy.toPath(), changed);
        return copy;
    }

    /** The server makes attributes of its own when an object is created, by midPoint or on the server. */
    @Test
    void attributesTheTargetSystemGenerates(MidPointConfigTester t) throws Exception {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, ResourceOptions.defaults()
                .generated("inetOrgPerson", "objectSid", "\"S-1-5-21-1-${sequence}\"")
                .generated("inetOrgPerson", "createdFor", "name.toUpperCase()"));

        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        assertThat((String) ldap.attribute(JDOE, "objectSid")).startsWith("S-1-5-21-1-");
        // midPoint reads it, which is what a mapping gets
        String shadowOid = mp.user("jdoe").getLinkRef().get(0).getOid();
        String shadow = mp.prismContext().xmlSerializer().serialize(
                mp.actor("administrator").get(ShadowType.class, shadowOid).value().asPrismObject());
        assertThat(shadow).contains("objectSid").contains((String) ldap.attribute(JDOE, "objectSid"));
        assertThat(ldap.attribute(JDOE, "createdFor")).isEqualTo(JDOE.toUpperCase(Locale.ROOT));
        ldap.addAccount("uid=other,ou=people,dc=example,dc=com", Map.of());
        assertThat((String) ldap.attribute("uid=other,ou=people,dc=example,dc=com", "objectSid"))
                .startsWith("S-1-5-21-1-").isNotEqualTo(ldap.attribute(JDOE, "objectSid"));
        ldap.addAccount("uid=given,ou=people,dc=example,dc=com", Map.of("objectSid", "S-1-1"));
        assertThat(ldap.attribute("uid=given,ou=people,dc=example,dc=com", "objectSid")).isEqualTo("S-1-1");
    }

    /** Through midPoint: an AD connector's resource reads what the directory made, at the tester's clock. */
    @Test
    void whatActiveDirectoryMakesIsRead(MidPointConfigTester t, @TempDir java.nio.file.Path dir) throws Exception {
        String ad = java.nio.file.Files.readString(new File(DIR, "resource-ldap.xml").toPath())
                .replace("connector-ldap/com.evolveum.polygon.connector.ldap.LdapConnector",
                        "connector-ldap/com.evolveum.polygon.connector.ldap.ad.AdLdapConnector")
                // the first sequence of the stored schema is inetOrgPerson's
                .replaceFirst("<xsd:sequence>", "<xsd:sequence><xsd:element name=\"objectSid\" type=\"xsd:string\"/>"
                        + "<xsd:element name=\"whenCreated\" type=\"xsd:string\"/>");
        java.nio.file.Path resource = java.nio.file.Files.writeString(dir.resolve("resource-ad.xml"), ad);
        t.clock().startAt(java.time.Instant.parse("2031-05-06T07:08:09Z"));
        MidPoint mp = t.midpoint();
        TargetSystem target = ldapWithJdoe(mp, resource.toFile(), ResourceOptions.defaults());

        mp.assign(UserType.class, "jdoe", STAFF_ROLE);

        assertThat((String) target.attribute(JDOE, "objectSid")).startsWith("S-1-5-21-");
        assertThat((String) target.attribute(JDOE, "whenCreated")).startsWith("20310506");
        String shadowOid = mp.user("jdoe").getLinkRef().get(0).getOid();
        assertThat(mp.prismContext().xmlSerializer().serialize(
                mp.actor("administrator").get(ShadowType.class, shadowOid).value().asPrismObject()))
                .contains((String) target.attribute(JDOE, "objectSid"));
    }

    /** A user with an account: the form passes the panels before activation's to fill it in. */
    @Test
    void theActivationOfAUserWithAnAccountIsFilledIn(MidPointConfigTester t) {
        ldapWithJdoe(t.midpoint(), ResourceOptions.defaults());
        t.midpoint().assign(UserType.class, "jdoe", STAFF_ROLE);

        t.editForm(UserType.class, "jdoe").set("activation/validTo", "2030-04-01T09:00:00Z").submit().saves();

        assertThat(t.midpoint().user("jdoe").getActivation().getValidTo()).isNotNull();
    }

    @Test
    void ldapMatchesDnsRegardlessOfCase(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, ResourceOptions.defaults()
                .computed("memberOf", "groupOfNames", "member").caseInsensitiveNames());
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);
        String upper = JDOE.toUpperCase(Locale.ROOT);

        assertThat(ldap.account(upper)).isNotNull();
        assertThatThrownBy(() -> ldap.addAccount(upper, Map.of())).hasMessageContaining("already exists");

        ldap.modifyGroup(STAFF, "member", upper);           // written in another case, e.g. by an LDAP tool
        assertThat(ldap.attributeValues(JDOE, "memberOf")).containsExactly(STAFF);
        mp.recompute(UserType.class, "jdoe");               // the membership is there: nothing added
        assertThat(ldap.groupValues(STAFF, "member")).containsExactly(upper);

        mp.unassign(UserType.class, "jdoe", STAFF_ROLE);   // midPoint removes uid=jdoe,...
        assertThat(ldap.accountNames()).isEmpty();
        assertThat(ldap.groupValues(STAFF, "member")).isEmpty();
    }

    @Test
    void dnsAreCaseSensitiveByDefault(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem ldap = ldapWithJdoe(mp, ResourceOptions.defaults().computed("memberOf", "groupOfNames", "member"));
        mp.assign(UserType.class, "jdoe", STAFF_ROLE);
        String upper = JDOE.toUpperCase(Locale.ROOT);

        assertThat(ldap.account(upper)).isNull();
        ldap.modifyGroup(STAFF, "member", upper);
        assertThat(ldap.attributeValues(JDOE, "memberOf")).isEmpty();
        mp.recompute(UserType.class, "jdoe");
        assertThat(ldap.groupValues(STAFF, "member")).containsExactlyInAnyOrder(upper, JDOE);
    }

    /**
     * SCIM ids. On 4.0 the identifier is {@code scimId} ({@code fixtures-4.0}): 4.0 cannot read back a shadow with an
     * attribute named {@code id} (the repository's parser takes it for the container id, a number).
     */
    @Test
    void scimMembersByIdAndComputedGroups(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem scim = mp.importResource(Fixtures.of(mp, new File(DIR, "resource-scim.xml")), SCIM_SERVICE);
        scim.addGroup("staff", Map.of());
        mp.importObject(new File(DIR, "role-scim-staff.xml"));
        mp.addObjectXml("<user " + Fixtures.NS + "><name>jdoe</name><fullName>John Doe</fullName></user>");

        mp.assign(UserType.class, "jdoe", SCIM_STAFF_ROLE);

        String jdoeId = scim.identifier("User", "jdoe");
        String staffId = scim.identifier("Group", "staff");
        assertThat(jdoeId).isNotEqualTo("jdoe");
        assertThat(scim.attribute("jdoe", "displayName")).isEqualTo("John Doe");
        assertThat(scim.groupValues("staff", "members")).containsExactly(jdoeId);
        assertThat(scim.attributeValues("jdoe", "groups")).containsExactly(staffId);

        // ids do not change on rename; a delete removes the member
        scim.renameAccount("jdoe", "john");
        assertThat(scim.groupValues("staff", "members")).containsExactly(jdoeId);
        scim.deleteAccount("john");
        assertThat(scim.groupValues("staff", "members")).isEmpty();
    }

    private static final File SCIM_ISSUED = new File(DIR, "resource-scim-issued.xml");
    private static final String SCIM_ISSUED_STAFF_ROLE = "10000000-0000-0000-0000-00000000c005";

    private static ResourceOptions scimIssued() {
        return ResourceOptions.defaults().namingAttribute("User", "userName").namingAttribute("Group", "displayName")
                .classIdentifier("User", "userId").classIdentifier("Group", "groupId");
    }

    /**
     * SCIM with an identifier of its own per class (userId, groupId), issued apart from the name, and no stored
     * schema: the mirror issues both, a group's members hold the users' identifiers, and the scenario API reads the
     * memberships through them (the accounts have no userId attribute: it is their identifier).
     */
    @Test
    void scimMembersByIdentifiersOfEachClass(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem scim = mp.importResource(Fixtures.of(mp, SCIM_ISSUED), scimIssued());
        scim.addGroup("staff", Map.of());
        mp.importObject(new File(DIR, "role-scim-issued-staff.xml"));
        mp.addObjectXml("<user " + Fixtures.NS + "><name>jdoe</name><fullName>John Doe</fullName>"
                + "<familyName>Doe</familyName></user>");

        mp.assign(UserType.class, "jdoe", SCIM_ISSUED_STAFF_ROLE);

        String jdoeId = scim.identifier("User", "jdoe");
        assertThat(jdoeId).isNotEqualTo("jdoe");
        assertThat(scim.accountIdentifier("jdoe")).isEqualTo(jdoeId);
        assertThat(scim.groupIdentifier("staff")).isNotEqualTo("staff").isEqualTo(scim.identifier("Group", "staff"));
        assertThat(scim.attribute("jdoe", "name.familyName")).isEqualTo("Doe");
        assertThat(scim.groupValues("staff", "members.User.value")).containsExactly(jdoeId);
        assertThat(t.target("SCIM issued").group("staff").members()).containsExactly("jdoe");
        t.target("SCIM issued").group("staff").hasMember("jdoe");
        assertThat(t.target("SCIM issued").account("jdoe").groups()).containsExactly("staff");

        // the members hold identifiers: a member that is a user's name is not that user (midPoint compares the userId)
        scim.addAccount("asmith", Map.of());
        String asmithId = scim.accountIdentifier("asmith");
        scim.modifyGroup("staff", "members.User.value", jdoeId, "asmith");
        assertThat(t.target("SCIM issued").group("staff").members()).containsExactly("jdoe");
        assertThatThrownBy(() -> t.target("SCIM issued").group("staff").hasMember("asmith"))
                .hasMessageContaining("expected the member asmith");
        assertThatThrownBy(() -> t.target("SCIM issued").account("asmith").memberOf("staff"))
                .hasMessageContaining("looked for userId [" + asmithId + "]");

        mp.unassign(UserType.class, "jdoe", SCIM_ISSUED_STAFF_ROLE);
        assertThat(scim.groupValues("staff", "members.User.value")).containsExactly("asmith");
        assertThat(t.target("SCIM issued").group("staff").members()).isEmpty();
    }

    /**
     * As a SCIM service keeps its groups: a user deleted is no member any more, whether the service deletes it or
     * midPoint does (which removes the user's identifier from the groups first: the association's referential
     * integrity); the users' read-only groups computed from the members.
     */
    @Test
    void scimIssuedIdentifiersWithReferentialIntegrity(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem scim = mp.importResource(Fixtures.of(mp, SCIM_ISSUED), scimIssued()
                .computed("groups", "Group", "members.User.value").referentialIntegrity());
        scim.addGroup("staff", Map.of());
        mp.importObject(new File(DIR, "role-scim-issued-staff.xml"));
        mp.addObjectXml("<user " + Fixtures.NS + "><name>jdoe</name><fullName>John Doe</fullName></user>");
        mp.addObjectXml("<user " + Fixtures.NS + "><name>asmith</name><fullName>Alice Smith</fullName></user>");
        mp.assign(UserType.class, "jdoe", SCIM_ISSUED_STAFF_ROLE);
        mp.assign(UserType.class, "asmith", SCIM_ISSUED_STAFF_ROLE);

        assertThat(scim.attributeValues("jdoe", "groups")).containsExactly(scim.groupIdentifier("staff"));
        assertThat(t.target("SCIM issued").group("staff").members()).containsExactlyInAnyOrder("jdoe", "asmith");

        scim.deleteAccount("jdoe");
        assertThat(t.target("SCIM issued").group("staff").members()).containsExactly("asmith");

        mp.deleteObject(UserType.class, "asmith");
        assertThat(scim.accountNames()).doesNotContain("asmith");
        assertThat(scim.groupValues("staff", "members.User.value")).isEmpty();
    }

    /**
     * 4.9 and later: the same memberships through an associationType on a simulated reference type
     * ({@code capabilities/configured/references}) in place of the object type's association.
     */
    @Test
    void scimMembersThroughReferenceTypes(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        assumeTrue(Lines.atLeast(mp, "4.9"), "association types are of 4.9 and later");
        TargetSystem scim = mp.importResource(new File(DIR, "resource-scim-references.xml"),
                scimIssued().referentialIntegrity());
        scim.addGroup("staff", Map.of());
        mp.importObject(new File(DIR, "role-scim-references-staff.xml"));
        mp.addObjectXml("<user " + Fixtures.NS + "><name>jdoe</name><fullName>John Doe</fullName></user>");

        mp.assign(UserType.class, "jdoe", "10000000-0000-0000-0000-00000000c006");

        assertThat(scim.groupValues("staff", "members.User.value")).containsExactly(scim.accountIdentifier("jdoe"));
        assertThat(t.target("SCIM references").group("staff").members()).containsExactly("jdoe");
        assertThat(t.target("SCIM references").account("jdoe").groups()).containsExactly("staff");

        scim.deleteAccount("jdoe");
        assertThat(scim.groupValues("staff", "members.User.value")).isEmpty();
    }

    /**
     * Without the class's identifier, userId is an attribute of the mirror's users that midPoint does not set: the
     * account has no value, so no membership, and the failure says what to give.
     */
    @Test
    void anAssociationByAnIdentifierNotGivenIsExplained(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem scim = mp.importResource(Fixtures.of(mp, SCIM_ISSUED), ResourceOptions.defaults()
                .namingAttribute("User", "userName").namingAttribute("Group", "displayName"));
        scim.addGroup("staff", Map.of());
        scim.addAccount("jdoe", Map.of());

        assertThatThrownBy(() -> t.target("SCIM issued").account("jdoe").memberOf("staff"))
                .hasMessageContaining("looked for userId []")
                .hasMessageContaining("identifier: { <class>: userId }");
    }

    @Test
    void scimInboundFromComputedGroups(MidPointConfigTester t) {
        MidPoint mp = t.midpoint();
        TargetSystem scim = mp.importResource(Fixtures.of(mp, new File(DIR, "resource-scim.xml")), SCIM_SERVICE);
        scim.addGroup("staff", Map.of());
        scim.addAccount("asmith", Map.of("displayName", "Alice Smith"));
        scim.modifyGroup("staff", "members", scim.identifier("User", "asmith"));

        mp.importAccount(SCIM, "asmith");                  // found by userName, not by id

        UserType user = mp.user("asmith");
        assertThat(user.getFullName().getOrig()).isEqualTo("Alice Smith");
        assertThat(user.getOrganization()).extracting(o -> o.getOrig())
                .containsExactly(scim.identifier("Group", "staff"));
    }

    private static TargetSystem ldapWithJdoe(MidPoint mp, ResourceOptions options) {
        return ldapWithJdoe(mp, new File(DIR, "resource-ldap.xml"), options);
    }

    private static TargetSystem ldapWithJdoe(MidPoint mp, File resource, ResourceOptions options) {
        TargetSystem ldap = mp.importResource(resource, options);
        ldap.addGroup(STAFF, Map.of("cn", "staff"));
        mp.importObject(new File(DIR, "role-ldap-staff.xml"));
        mp.addObjectXml("<user " + Fixtures.NS + "><name>jdoe</name><fullName>John Doe</fullName>"
                + "<familyName>Doe</familyName></user>");
        return ldap;
    }
}
