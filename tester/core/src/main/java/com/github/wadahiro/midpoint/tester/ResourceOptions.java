package com.github.wadahiro.midpoint.tester;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What {@link MidPoint#importResource(java.io.File, ResourceOptions)} needs to know about the real resource that its
 * definition does not say.
 *
 * <ul>
 *   <li>Which attribute names the resource's objects (ConnId's {@code __NAME__}, e.g. LDAP {@code dn}) and which is
 *       their primary identifier ({@code __UID__}, e.g. {@code entryUUID}) is normally read from the stored resource
 *       {@code <schema>} that midPoint keeps in the definition, so a definition exported from a running midPoint needs
 *       no options. Set them for hand-written definitions without a stored schema (they then apply to every object
 *       class); a definition that uses {@code icfs:name} needs none.</li>
 *   <li>What the target system does by itself, beyond storing what midPoint writes: attributes it computes from
 *       memberships ({@link #computed}), keeping references valid ({@link #referentialIntegrity()}) and matching names
 *       regardless of case ({@link #caseInsensitiveNames()}).</li>
 * </ul>
 */
public final class ResourceOptions {

    /** An attribute the target system computes, see {@link #computed}. */
    public static final class Computed {
        public final String attribute;
        public final String sourceObjectClass;
        public final String sourceAttribute;

        Computed(String attribute, String sourceObjectClass, String sourceAttribute) {
            this.attribute = localName(attribute);
            this.sourceObjectClass = localName(sourceObjectClass);
            this.sourceAttribute = localName(sourceAttribute);
        }
    }

    private final String namingAttribute;
    private final String identifier;
    private final List<Computed> computed;
    /** Null: as each association's definition says. */
    private final Boolean referentialIntegrity;
    private final boolean caseInsensitiveNames;
    /** The real connector: null on the mirror. */
    private final Real realConnector;
    /** {object class, attribute}: attributes of the mirror's classes that schemaHandling does not name. */
    private final List<String[]> attributes;
    /** The naming attribute of an object class, over {@link #namingAttribute}. */
    private final java.util.Map<String, String> classNaming;
    /** A file with the resource's stored schema (as exported from a midPoint connected to the real resource). */
    private final java.nio.file.Path schema;
    /** The identifier a created object gets (see {@link #identifier(String, String, boolean)}), or null. */
    private final IssuedIdentifier identifierValue;
    /** How the target system keeps the values of multi-valued attributes ({@link #multiValued}, {@link #store}...). */
    private final List<StoredValues> multiValued;
    /** The identifier of an object class, over {@link #identifier} ({@link #classIdentifier} by class). */
    private final java.util.Map<String, String> classIdentifier;
    /**
     * {objectClass, attribute, expression} of {@link #generated(String, String, String)}, and with a fourth element
     * those of {@link #updated}.
     */
    private final List<String[]> generated;

    private ResourceOptions(String namingAttribute, String identifier, List<Computed> computed,
            Boolean referentialIntegrity, boolean caseInsensitiveNames, Real realConnector,
            List<String[]> attributes, java.util.Map<String, String> classNaming, java.nio.file.Path schema,
            IssuedIdentifier identifierValue, List<StoredValues> multiValued,
            java.util.Map<String, String> classIdentifier, List<String[]> generated) {
        this.generated = Collections.unmodifiableList(generated);
        this.namingAttribute = namingAttribute;
        this.identifier = identifier;
        this.computed = Collections.unmodifiableList(computed);
        this.referentialIntegrity = referentialIntegrity;
        this.caseInsensitiveNames = caseInsensitiveNames;
        this.realConnector = realConnector;
        this.attributes = Collections.unmodifiableList(attributes);
        this.classNaming = Collections.unmodifiableMap(classNaming);
        this.schema = schema;
        this.identifierValue = identifierValue;
        this.multiValued = Collections.unmodifiableList(multiValued);
        this.classIdentifier = Collections.unmodifiableMap(classIdentifier);
    }

    public static ResourceOptions defaults() {
        return new ResourceOptions(null, null, List.of(), null, false, null, List.of(), java.util.Map.of(), null,
                null, List.of(), java.util.Map.of(), List.of());
    }

    /** Attribute that names objects on the resource, e.g. {@code "dn"} (a {@code ri:} attribute). */
    public ResourceOptions namingAttribute(String attribute) {
        return new ResourceOptions(attribute, identifier, computed, referentialIntegrity,
                caseInsensitiveNames, realConnector, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * Attribute that names the objects of one object class (e.g. {@code "group"}, {@code "displayName"}), over
     * {@link #namingAttribute(String)} for that class: a resource without a stored schema whose classes are named by
     * different attributes.
     */
    public ResourceOptions namingAttribute(String objectClass, String attribute) {
        java.util.Map<String, String> map = new java.util.LinkedHashMap<>(classNaming);
        map.put(localName(objectClass), localName(attribute));
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, attributes, map, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * The resource's stored schema, from this file: the {@code <schema>} element copied as it is out of the resource
     * exported from a midPoint that has connected to the real resource (the usual prefixes are declared for it; the
     * first {@code <schema>} with a {@code definition} in the file is used, so a whole export works too). A definition
     * deployed without it (midPoint fetches the schema from the real connector) gets the mirror's classes, attributes,
     * multiplicities, naming attributes and identifiers from it, as in production, instead of from schemaHandling.
     */
    public ResourceOptions schema(java.nio.file.Path file) {
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, attributes, classNaming, file, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * An attribute the target system makes when it creates an object of the class, such as Active Directory's
     * {@code objectSid} or {@code whenCreated} (the mirror only): the Groovy expression gets {@code name},
     * {@code attributes} (those the object is created with), {@code uid}, {@code now} and {@code sequence} (a number no
     * other object got), and returns a value of the attribute's type, or a list for a multi-valued one. A value the
     * create gives is kept. An attribute the class does not have is added, read only, as a string.
     */
    public ResourceOptions generated(String objectClass, String attribute, String expression) {
        List<String[]> list = new java.util.ArrayList<>(generated);
        list.add(new String[] { objectClass, attribute, expression });
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, list);
    }

    /**
     * An attribute the target system makes when it creates an object of the class and again each time it changes one,
     * such as a modification time or a version (the mirror only). Changed means an operation left the object other
     * than it was (a rename, and references the system itself rewrites, too); a value the operation itself writes is
     * kept. The expression gets what {@link #generated} gets, and {@code values} (the attribute's values so far),
     * {@code created} and {@code changed} (the names of the attributes the operation changed). Not with
     * {@link #generated} of the same attribute.
     */
    public ResourceOptions updated(String objectClass, String attribute, String expression) {
        List<String[]> list = new java.util.ArrayList<>(generated);
        list.add(new String[] { objectClass, attribute, expression, "updated" });
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, list);
    }

    /** {objectClass, attribute, expression} of each {@link #generated(String, String, String)}. */
    public List<String[]> generatedAttributes() {
        return generated.stream().filter(g -> g.length == 3).collect(java.util.stream.Collectors.toList());
    }

    /** {objectClass, attribute, expression, ...} of each {@link #updated}. */
    public List<String[]> updatedAttributes() {
        return generated.stream().filter(g -> g.length == 4).collect(java.util.stream.Collectors.toList());
    }

    /** The file of {@link #schema(java.nio.file.Path)}, or null. */
    public java.nio.file.Path schema() {
        return schema;
    }

    /**
     * Primary identifier of the resource's objects, e.g. {@code "entryUUID"} (a {@code ri:} attribute), generated by
     * the target system so that a rename keeps the identity. Without it the name is the identifier. {@code icfs:uid}
     * is ConnId's {@code __UID__} without a native name, which a stored schema shows as {@code icfs:uid} beside
     * {@code icfs:name}: the target system issues it apart from the name (a stored schema does not say so).
     */
    public ResourceOptions identifier(String attribute) {
        checkIdentifier(attribute);
        return new ResourceOptions(namingAttribute, attribute, computed, referentialIntegrity,
                caseInsensitiveNames, realConnector, attributes, classNaming, schema, null, multiValued, classIdentifier, generated);
    }

    /**
     * The primary identifier of one object class, over {@link #identifier(String)}: a target system whose classes
     * each have an identifier of their own that it issues on create, apart from the name, e.g. SCIM's users and groups
     * ({@code userId}, {@code groupId}), where a group holds its members by the users' identifiers. The mirror
     * issues a random UUID for it (manifest: {@code identifier: { User: userId, Group: groupId }}).
     */
    public ResourceOptions classIdentifier(String objectClass, String attribute) {
        checkIdentifier(attribute);
        java.util.Map<String, String> map = new java.util.LinkedHashMap<>(classIdentifier);
        map.put(localName(objectClass), localName(attribute));
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, attributes, classNaming, schema, identifierValue, multiValued, map, generated);
    }

    /**
     * The primary identifier, made by the target system when an object is created as the Groovy expression says: a
     * value the target system issues, like a certificate's serial and validity in its identifier. The expression gets
     * {@code name} (the created object's name, ConnId's {@code __NAME__}), {@code attributes} (its other attributes,
     * name -> list of values) and {@code now} (the tester's clock, an {@code Instant}), and returns the identifier:
     * {@code "name + '/' + now.toEpochMilli()"}.
     */
    public ResourceOptions identifier(String attribute, String value) {
        return identifier(attribute, value, false);
    }

    /**
     * {@link #identifier(String, String)}; with {@code adoptExisting}, creating an object whose identifier (as the
     * expression makes it) is already on the target system adds nothing and returns that object, instead of failing
     * as an existing object: a target system whose create of an identifier it issued before only hands it back, like a
     * certificate service given a certificate it already holds.
     */
    public ResourceOptions identifier(String attribute, String value, boolean adoptExisting) {
        checkIdentifier(attribute);
        return new ResourceOptions(namingAttribute, attribute, computed, referentialIntegrity,
                caseInsensitiveNames, realConnector, attributes, classNaming, schema,
                new IssuedIdentifier(value, adoptExisting), multiValued, classIdentifier, generated);
    }

    /** The expression of {@link #identifier(String, String, boolean)}, and whether a create adopts an existing one. */
    private static final class IssuedIdentifier {
        final String expression;
        final boolean adoptExisting;

        IssuedIdentifier(String expression, boolean adoptExisting) {
            this.expression = expression;
            this.adoptExisting = adoptExisting;
        }
    }

    private static void checkIdentifier(String attribute) {
        if (attribute != null && attribute.startsWith("icfs:") && !attribute.equals("icfs:uid")) {
            throw new IllegalArgumentException("identifier " + attribute + ": a ri: attribute, or icfs:uid");
        }
    }

    /** Whether the identifier is ConnId's {@code __UID__} without a native name ({@code icfs:uid}). */
    public boolean identifierIsConnIdUid() {
        return identifier != null && identifier.startsWith("icfs:");
    }

    /** The expression of {@link #identifier(String, String)}, or null. */
    public String identifierValue() {
        return identifierValue != null ? identifierValue.expression : null;
    }

    /** Whether creating an object whose identifier is there adopts it ({@link #identifier(String, String, boolean)}). */
    public boolean identifierAdoptsExisting() {
        return identifierValue != null && identifierValue.adoptExisting;
    }

    /**
     * A read-only attribute the target system computes from the members of another object class, like LDAP's
     * {@code memberOf} from {@code groupOfNames}' {@code member}, or SCIM's {@code groups} from {@code Group}'s
     * {@code members}: {@code computed("memberOf", "groupOfNames", "member")}.
     *
     * The {@code schemaHandling} association that uses the source attribute tells which object class gets the
     * attribute (the one whose objects are the members) and whether members are referred to by name or by identifier;
     * the computed values refer to the source objects the same way.
     */
    public ResourceOptions computed(String attribute, String sourceObjectClass, String sourceAttribute) {
        List<Computed> list = new ArrayList<>(computed);
        list.add(new Computed(attribute, sourceObjectClass, sourceAttribute));
        return new ResourceOptions(namingAttribute, identifier, list, referentialIntegrity,
                caseInsensitiveNames, realConnector, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * The target system keeps the references of all the {@code schemaHandling} associations valid, like LDAP's refint
     * overlay, Active Directory or SCIM: renaming an object rewrites the values that refer to it by name, deleting it
     * removes them. Without this option, only those of the associations whose definition says the resource does it
     * ({@code explicitReferentialIntegrity} false, which also keeps midPoint from repairing them); midPoint keeps the
     * others valid itself for its own renames and deletes. Ask for it when the target system does it although the
     * definition does not say so, and the test renames or deletes on the target system.
     */
    public ResourceOptions referentialIntegrity() {
        return referentialIntegrity(true);
    }

    /**
     * {@code true}: {@link #referentialIntegrity()}. {@code false}: the target system leaves every reference as it is,
     * whatever the definition says.
     */
    public ResourceOptions referentialIntegrity(boolean keep) {
        return new ResourceOptions(namingAttribute, identifier, computed, keep,
                caseInsensitiveNames, realConnector, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * The target system matches names regardless of case, like LDAP DNs ({@code uid=jdoe,ou=people,...} is
     * {@code UID=JDoe,OU=People,...}) or Active Directory: looking objects up by name, the uniqueness of names, search
     * filters on names, and the references by name of the {@code schemaHandling} associations (finding the members of
     * a group, removing a member, computed attributes, referential integrity). Values are stored and returned as they
     * were written. Off by default; references by a generated identifier stay case sensitive.
     */
    public ResourceOptions caseInsensitiveNames() {
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, true,
                realConnector, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * Keeps the resource on its real connector instead of the mirror; supported for the CSV connector
     * ({@code com.evolveum.polygon.connector-csv}) and the LDAP connector ({@code com.evolveum.polygon.connector-ldap},
     * {@code LdapConnector}) the midPoint line ships. The connector reads and writes a file, or talks to an in-memory
     * LDAP server, that the tester creates; what is overridden in the definition for that is listed in the README
     * ("Real connectors"). Then {@link MidPoint#csv(String)} or {@link MidPoint#ldap(String)} give that file or
     * server, and {@link MidPoint#target(String)} the same {@link TargetSystem} view as on a mirror.
     *
     * With the LDAP connector, {@link #referentialIntegrity()} turns on the server's referential integrity for the
     * association attributes of {@code schemaHandling}; the other options are for mirrors only.
     */
    public ResourceOptions realConnector() {
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                Real.STAND_IN, attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * Keeps the resource on its own connector, any connector on the test's class path, reaching a real system the
     * test provides (experimental): {@code properties} set over its configuration properties (local names), then
     * {@link RealSystem#configuration()}; the tester saves and restores the system's data through {@code system}, or,
     * with {@link #NO_RESTORE}, not at all.
     */
    public ResourceOptions realConnector(RealSystem system, java.util.Map<String, String> properties) {
        return realConnector(() -> system, properties);
    }

    /** The same, with the system made when the resource is first loaded (the manifest's {@code system} class). */
    public ResourceOptions realConnector(java.util.function.Supplier<RealSystem> system,
            java.util.Map<String, String> properties) {
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                new Real(system, properties), attributes, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /**
     * For {@link #realConnector(RealSystem, java.util.Map)}: a system whose data the tester does not restore (manifest
     * {@code restore: none}); a test then starts from the system as earlier tests left it, and a checkpoint fails.
     */
    public static final RealSystem NO_RESTORE = new RealSystem() {
        @Override
        public Object capture() {
            return null;
        }

        @Override
        public void restore(Object captured) {
        }
    };

    /** How a resource keeps its real connector: the tester's stand-in (CSV, LDAP), or a system the test provides. */
    public static final class Real {
        static final Real STAND_IN = new Real(null, java.util.Map.of());

        private final java.util.function.Supplier<RealSystem> supplier;
        private RealSystem system;
        public final java.util.Map<String, String> properties;

        Real(java.util.function.Supplier<RealSystem> supplier, java.util.Map<String, String> properties) {
            this.supplier = supplier;
            this.properties = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(properties));
        }

        /** Whether the test provides the system (else the tester's stand-in). */
        public boolean provided() {
            return supplier != null;
        }

        /** The system the test provides, made on the first call; null: the tester's stand-in. */
        public synchronized RealSystem system() {
            if (system == null && supplier != null) {
                system = supplier.get();
            }
            return system;
        }
    }

    /** How the resource keeps its real connector; null on the mirror. */
    public Real real() {
        return realConnector;
    }

    /**
     * An attribute of the object class (e.g. {@code "user"}) on the real resource that {@code schemaHandling} does not
     * name, e.g. one only a script reads ({@code basic.getAttributeValue(projection, "category")}): without a stored
     * schema the mirror has only the attributes {@code schemaHandling} names.
     */
    public ResourceOptions attribute(String objectClass, String attribute) {
        List<String[]> list = new ArrayList<>(attributes);
        list.add(new String[] { localName(objectClass), localName(attribute) });
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, list, classNaming, schema, identifierValue, multiValued, classIdentifier, generated);
    }

    /** The {@link #attribute}s as {object class, attribute}. */
    public List<String[]> attributes() {
        return attributes;
    }

    /**
     * How the target system keeps the values of one multi-valued attribute of an object class: as written (a plain
     * list), one per key ({@link #keyedValues}) or as an expression says ({@link #store}).
     */
    public static final class StoredValues {
        public final String objectClass;
        public final String attribute;
        /** The separator of {@code key<separator>value} values kept one per key, or null. */
        public final String keySeparator;
        /** The Groovy expression that makes the values kept, or null. */
        public final String expression;

        StoredValues(String objectClass, String attribute, String keySeparator, String expression) {
            this.objectClass = localName(objectClass);
            this.attribute = localName(attribute);
            this.keySeparator = keySeparator;
            this.expression = expression;
        }
    }

    /**
     * An attribute of the object class that is multi-valued on the real resource (e.g. a list of parameters): without
     * a stored schema the mirror makes the attributes {@code schemaHandling} names single-valued unless their
     * {@code limitations/maxOccurs} says otherwise. The attribute need not be named by {@code schemaHandling}.
     */
    public ResourceOptions multiValued(String objectClass, String attribute) {
        return withValues(new StoredValues(objectClass, attribute, null, null));
    }

    /**
     * An attribute whose values are {@code key<separator>value} and which the target system keeps one per key, as a
     * map: a value added replaces the value of its key, a value removed removes its key whatever its value (e.g.
     * Guacamole's connection {@code parameters}, {@code disable-paste=false} replacing {@code disable-paste=true}).
     * The attribute is multi-valued; without a stored schema it need not be named by {@code schemaHandling}. A
     * shortcut of {@link #store} for this common case.
     */
    public ResourceOptions keyedValues(String objectClass, String attribute, String separator) {
        if (separator == null || separator.isEmpty()) {
            throw new IllegalArgumentException("keyedValues " + attribute + ": a separator is needed");
        }
        return withValues(new StoredValues(objectClass, attribute, separator, null));
    }

    /**
     * The values the target system keeps of a multi-valued attribute when midPoint writes it, as a Groovy expression
     * says: what a target system does beyond storing the values (keeping one per key, normalizing case, sorting,
     * adding a default). The expression gets {@code values} (the values kept so far; empty on create), {@code add}
     * and {@code remove} (the values midPoint adds and removes; on create the values it creates the object with are
     * {@code add}), {@code replace} (the values midPoint replaces them with, or null) and {@code name} (the object's
     * name), and returns the values to keep (a collection; empty or null: none). E.g. lower case and sorted:
     * {@code ((replace ?: values) - remove + add).collect { it.toLowerCase() }.unique().sort()}.
     * The attribute is multi-valued; without a stored schema it need not be named by {@code schemaHandling}.
     */
    public ResourceOptions store(String objectClass, String attribute, String expression) {
        if (expression == null || expression.trim().isEmpty()) {
            throw new IllegalArgumentException("store " + attribute + ": an expression is needed");
        }
        return withValues(new StoredValues(objectClass, attribute, null, expression));
    }

    private ResourceOptions withValues(StoredValues values) {
        List<StoredValues> list = new ArrayList<>(multiValued);
        for (StoredValues v : list) {
            if (v.objectClass.equals(values.objectClass) && v.attribute.equals(values.attribute)
                    && (v.keySeparator != null || v.expression != null)
                    && (values.keySeparator != null || values.expression != null)) {
                throw new IllegalArgumentException(values.objectClass + "/" + values.attribute
                        + ": either keyedValues or store, once");
            }
        }
        list.add(values);
        return new ResourceOptions(namingAttribute, identifier, computed, referentialIntegrity, caseInsensitiveNames,
                realConnector, attributes, classNaming, schema, identifierValue, list, classIdentifier, generated);
    }

    /** The attributes of {@link #multiValued}, {@link #keyedValues} and {@link #store}. */
    public List<StoredValues> storedValues() {
        return multiValued;
    }

    public boolean isRealConnector() {
        return realConnector != null;
    }

    /** Local name of the naming attribute, or null. */
    public String namingAttribute() {
        return localName(namingAttribute);
    }

    /** Local name of the naming attribute of the object class (its own, else the resource's), or null. */
    public String namingAttributeOf(String objectClass) {
        String own = classNaming.get(localName(objectClass));
        return own != null ? own : namingAttribute();
    }

    /** The identifier of the object class ({@link #classIdentifier}), else {@link #identifier()}. */
    public String identifierOf(String objectClass) {
        String own = classIdentifier.get(localName(objectClass));
        return own != null ? own : identifier();
    }

    /** Local name of the identifier (a {@code ri:} attribute), or null; null also for {@code icfs:uid}. */
    public String identifier() {
        return identifierIsConnIdUid() ? null : localName(identifier);
    }

    public List<Computed> computedAttributes() {
        return computed;
    }

    /** What {@link #referentialIntegrity(boolean)} asked for, or null: as each association's definition says. */
    public Boolean referentialIntegrityAsked() {
        return referentialIntegrity;
    }

    /** Whether {@link #referentialIntegrity()} asked for all associations. */
    public boolean hasReferentialIntegrity() {
        return Boolean.TRUE.equals(referentialIntegrity);
    }

    public boolean hasCaseInsensitiveNames() {
        return caseInsensitiveNames;
    }

    private static String localName(String name) {
        return name == null ? null : name.substring(name.indexOf(':') + 1);
    }
}
