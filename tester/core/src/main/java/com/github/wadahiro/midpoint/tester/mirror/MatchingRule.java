package com.github.wadahiro.midpoint.tester.mirror;

import org.identityconnectors.framework.common.objects.AttributeInfo;

/**
 * The matching rule a real connector's schema gives an attribute, which midPoint reads from the ConnId subtype: how
 * midPoint and the target system compare its values.
 */
public enum MatchingRule {

    DISTINGUISHED_NAME("distinguishedName", AttributeInfo.Subtypes.STRING_LDAP_DN, true),
    STRING_IGNORE_CASE("stringIgnoreCase", AttributeInfo.Subtypes.STRING_CASE_IGNORE, true),
    UUID("uuid", AttributeInfo.Subtypes.STRING_UUID, true),
    XML("xml", AttributeInfo.Subtypes.STRING_XML, false);

    /** The local name of the rule in a stored schema's {@code a:matchingRule}. */
    public final String schemaName;
    /** Passed as this enum: midPoint compares its {@code toString()}, which is not the constant's name. */
    public final AttributeInfo.Subtypes connIdSubtype;
    public final boolean ignoresCase;

    MatchingRule(String schemaName, AttributeInfo.Subtypes connIdSubtype, boolean ignoresCase) {
        this.schemaName = schemaName;
        this.connIdSubtype = connIdSubtype;
        this.ignoresCase = ignoresCase;
    }

    /** Null for a rule no ConnId subtype stands for, which no connector's schema can give. */
    public static MatchingRule ofSchemaName(String schemaName) {
        for (MatchingRule rule : values()) {
            if (rule.schemaName.equals(schemaName)) {
                return rule;
            }
        }
        return null;
    }

    public static boolean ignoresCase(MatchingRule rule) {
        return rule != null && rule.ignoresCase;
    }
}
