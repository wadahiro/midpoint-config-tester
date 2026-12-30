package com.github.wadahiro.midpoint.tester.mirror;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * In-memory content of one mirrored resource, shared (statically, through {@link MirrorStore}) by the test code and the
 * connector, which midPoint loads from a separate bundle class loader. Not part of the connector bundle on purpose.
 *
 * Besides storing objects, it does what the target system does by itself: computed attributes (see
 * {@link MirrorClass#computed}), referential integrity of the references between its objects and, if asked, matching
 * names and references by name regardless of case (like LDAP DNs).
 */
public final class MirrorResource {

    public final String instanceId;
    private final Map<String, MirrorClass> classes = new LinkedHashMap<>();
    /** The references between objects (the associations). */
    private List<MirrorLink> references = List.of();
    /** Whether references are kept valid on rename and delete. */
    /** Whether names, and references by name, match regardless of case. */
    private boolean caseInsensitiveNames;
    /** Whether the scripts midPoint runs on the resource fail (as a communication error); undone by a reset. */
    private boolean scriptsFail;
    /** ConnId object class name -> uid -> object. */
    private final Map<String, Map<String, MirrorObject>> objects = new LinkedHashMap<>();
    /** Live synchronization tokens of all mirrors: never reused, so a token from a restored database stays valid. */
    private static final AtomicInteger TOKENS = new AtomicInteger();
    /** The stored objects at each token, which live synchronization compares the content with (not restored). */
    private final Map<Integer, Map<String, Map<String, MirrorObject>>> syncPoints = new LinkedHashMap<>();

    /** Definitions and content at one moment, see {@link #capture()}. */
    public static final class Snapshot {
        final Map<String, MirrorClass> classes;
        final List<MirrorLink> references;
        final boolean caseInsensitiveNames;
        final boolean scriptsFail;
        final Map<String, Map<String, MirrorObject>> objects;
        final long issuedByDirectory;

        Snapshot(Map<String, MirrorClass> classes, List<MirrorLink> references, boolean caseInsensitiveNames,
                boolean scriptsFail, Map<String, Map<String, MirrorObject>> objects, long issuedByDirectory) {
            this.issuedByDirectory = issuedByDirectory;
            this.classes = classes;
            this.references = references;
            this.caseInsensitiveNames = caseInsensitiveNames;
            this.scriptsFail = scriptsFail;
            this.objects = objects;
        }
    }

    /** The last number a directory's attributes were made from: per resource, restored with the content. */
    private long issuedByDirectory;

    private String name;

    public MirrorResource(String instanceId) {
        this.instanceId = instanceId;
    }

    /**
     * Defines (or redefines, keeping the content) the object classes and the references between their objects, and
     * whether the target system keeps the references valid and matches names regardless of case.
     */
    public synchronized void define(List<MirrorClass> definitions, List<MirrorLink> references,
            boolean caseInsensitiveNames) {
        for (MirrorClass c : definitions) {
            classes.put(c.connIdName, c);
            objects.computeIfAbsent(c.connIdName, k -> new LinkedHashMap<>());
        }
        this.references = List.copyOf(references);
        this.caseInsensitiveNames = caseInsensitiveNames;
    }

    /** The resource's name, for messages; its instance id while the resource is not named. */
    public synchronized String name() {
        return name != null ? name : instanceId;
    }

    public synchronized void name(String name) {
        this.name = name;
    }

    /** Whether the scripts midPoint runs on the resource fail, as a communication error would. */
    public synchronized boolean scriptsFail() {
        return scriptsFail;
    }

    public synchronized void scriptsFail(boolean fail) {
        this.scriptsFail = fail;
    }

    public synchronized boolean caseInsensitiveNames() {
        return caseInsensitiveNames;
    }

    /**
     * Whether values of the attribute are names, matched regardless of case if {@link #caseInsensitiveNames()}: the
     * references by name the class holds and its computed attributes that refer by name. (ConnId's {@code __NAME__},
     * and {@code __UID__} if it is the name, are names too.)
     */
    public synchronized boolean holdsNames(MirrorClass c, String attribute) {
        MirrorLink computed = c.computed.get(attribute);
        if (computed != null) {
            return !computed.byUid;
        }
        for (MirrorLink link : references) {
            if (link.holderClass.equals(c.connIdName) && link.holderAttribute.equals(attribute)) {
                return !link.byUid || !classes.get(link.valueClass).generatedUid();
            }
        }
        return false;
    }

    public synchronized List<MirrorClass> classes() {
        return new ArrayList<>(classes.values());
    }

    public synchronized MirrorClass byConnIdName(String connIdName) {
        MirrorClass c = classes.get(connIdName);
        if (c == null) {
            throw new IllegalArgumentException("Unknown object class " + connIdName + " on mirror " + instanceId);
        }
        return c;
    }

    /** By the name midPoint shows (or the ConnId name). */
    public synchronized MirrorClass byName(String name) {
        for (MirrorClass c : classes.values()) {
            if (c.midPointName.equals(name) || c.connIdName.equals(name)) {
                return c;
            }
        }
        throw new IllegalArgumentException("Unknown object class " + name + " on mirror " + instanceId
                + "; known: " + classes.keySet());
    }

    /**
     * Adds an object; returns its uid. Fails if the name is taken, or if the identifier is, unless the class adopts an
     * existing one ({@link MirrorClass#uidAdoptsExisting}): then it adds nothing and returns that identifier.
     */
    public synchronized String add(MirrorClass c, MirrorObject object) {
        String issued = c.uidValue != null ? issuedUid(c, object) : null;
        if (issued != null && c.uidAdoptsExisting && objects.get(c.connIdName).containsKey(issued)) {
            return issued;
        }
        if (findByName(c, object.name) != null) {
            throw new IllegalStateException("Object " + object.name + " already exists");
        }
        object.uid = issued != null ? issued : c.generatedUid() ? UUID.randomUUID().toString() : object.name;
        if (objects.get(c.connIdName).containsKey(object.uid)) {
            throw new IllegalStateException("Object " + object.uid + " already exists");
        }
        generate(c, object);
        objects.get(c.connIdName).put(object.uid, object);
        return object.uid;
    }

    /**
     * The values of the attribute the target system keeps, as its expression ({@link MirrorAttribute#storeExpression})
     * makes them of the values kept so far and what midPoint writes.
     */
    public List<Object> storedValues(MirrorClass c, MirrorAttribute attribute, String objectName, List<Object> values,
            List<Object> add, List<Object> remove, List<Object> replace) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("values", new ArrayList<>(values));
        variables.put("add", new ArrayList<>(add));
        variables.put("remove", new ArrayList<>(remove));
        variables.put("replace", replace != null ? new ArrayList<>(replace) : null);
        variables.put("name", objectName);
        Object kept = evaluate(attribute.storeExpression, variables, "The store expression of " + c.midPointName
                + "/" + attribute.name + " failed for " + objectName);
        List<Object> out = new ArrayList<>();
        if (kept instanceof java.util.Collection) {
            out.addAll((java.util.Collection<?>) kept);
        } else if (kept != null) {
            out.add(kept);
        }
        return out;
    }

    /** Evaluates the Groovy code with the variables. */
    private static Object evaluate(String code, Map<String, Object> variables, String failure) {
        try {
            // Groovy by reflection: midPoint's, on the test's class path (this class is not in the connector bundle)
            Class<?> bindingClass = Class.forName("groovy.lang.Binding");
            Object binding = bindingClass.getConstructor(Map.class).newInstance(variables);
            Class<?> shellClass = Class.forName("groovy.lang.GroovyShell");
            Object shell = shellClass.getConstructor(bindingClass).newInstance(binding);
            return shellClass.getMethod("evaluate", String.class).invoke(shell, code);
        } catch (java.lang.reflect.InvocationTargetException e) {
            // not IllegalStateException: the connector reports that as an existing object
            throw new IllegalArgumentException(failure + ": " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Groovy is not on the class path", e);
        }
    }

    /** The attributes the target system makes for an object created without them. */
    private void generate(MirrorClass c, MirrorObject object) {
        long number = 0;
        // one time per operation: an object is modified when it is created
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC);
        for (MirrorAttribute attribute : c.attributes.values()) {
            if (object.attributes.containsKey(attribute.name)) {
                continue;
            }
            if (attribute.generateExpression == null && attribute.updateExpression == null) {
                if (attribute.madeByDirectory) {
                    // one number per object, so its SID and its update sequence number belong together
                    number = number != 0 ? number : ++issuedByDirectory;
                    Object value = directoryValue(attribute, number, now);
                    if (value != null) {
                        object.attributes.put(attribute.name, new ArrayList<>(List.of(value)));
                    }
                }
                continue;
            }
            Map<String, Object> variables = new LinkedHashMap<>();
            variables.put("name", object.name);
            variables.put("attributes", new LinkedHashMap<>(object.attributes));
            variables.put("uid", object.uid);
            variables.put("now", java.time.Instant.now());
            variables.put("sequence", TOKENS.incrementAndGet());
            String expression = attribute.generateExpression;
            if (attribute.updateExpression != null) {
                expression = attribute.updateExpression;
                variables.put("values", new ArrayList<>());
                variables.put("created", true);
                variables.put("changed", new java.util.LinkedHashSet<>(object.attributes.keySet()));
            }
            String failure = "The " + (attribute.updateExpression != null ? "updated" : "generated")
                    + " expression of " + c.midPointName + "/" + attribute.name + " failed for " + object.name;
            put(object, attribute, evaluate(expression, variables, failure), failure);
        }
    }

    /** Puts what an expression made: typed, nulls left out, none removing the attribute. */
    private static void put(MirrorObject object, MirrorAttribute attribute, Object made, String failure) {
            List<Object> values = new ArrayList<>();
        for (Object value : made instanceof java.util.Collection ? (java.util.Collection<?>) made
                : java.util.Collections.singletonList(made)) {
            if (value != null) {
                values.add(typed(attribute, value, failure));
            }
        }
        if (values.size() > 1 && !attribute.multiValued) {
            throw new IllegalArgumentException(failure + ": " + values.size() + " values for a single-valued one");
        }
        if (values.isEmpty()) {
            object.attributes.remove(attribute.name);
        } else {
            object.attributes.put(attribute.name, values);
        }
    }

    /** The directory's attributes it sets anew on every change. */
    private static final java.util.Set<String> CHANGE_TIMES =
            java.util.Set.of("modifyTimestamp", "whenChanged", "uSNChanged");

    /**
     * Runs an operation that changes the object in place, then, if it left the object other than it was, makes what
     * the target system makes of a change ({@link MirrorAttribute#updateExpression}, modification times).
     */
    public synchronized <T> T changing(MirrorClass c, MirrorObject object, java.util.function.Supplier<T> operation) {
        MirrorObject before = object.copy();
        T result = operation.get();
        changed(c, before, object, false);
        return result;
    }

    /**
     * @param followed the system only rewrote or removed a reference, the referred object renamed or deleted: a
     *     directory leaves the holder's modification times then (OpenLDAP's refint does), the user's expressions run
     */
    private void changed(MirrorClass c, MirrorObject before, MirrorObject object, boolean followed) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        java.util.Set<String> all = new java.util.LinkedHashSet<>(before.attributes.keySet());
        all.addAll(object.attributes.keySet());
        for (String name : all) {
            if (!sameValues(before.attributes.get(name), object.attributes.get(name))) {
                names.add(name);
            }
        }
        if (names.isEmpty() && java.util.Objects.equals(before.name, object.name)
                && java.util.Objects.equals(before.enabled, object.enabled)
                && java.util.Objects.equals(before.password, object.password)) {
            return;
        }
        long number = 0;
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC);
        for (MirrorAttribute attribute : c.attributes.values()) {
            if (names.contains(attribute.name)) {
                // written by the operation itself
                continue;
            }
            if (attribute.updateExpression != null) {
                Map<String, Object> variables = new LinkedHashMap<>();
                variables.put("name", object.name);
                variables.put("attributes", new LinkedHashMap<>(object.attributes));
                variables.put("uid", object.uid);
                variables.put("now", java.time.Instant.now());
                variables.put("sequence", TOKENS.incrementAndGet());
                variables.put("values",
                        new ArrayList<>(object.attributes.getOrDefault(attribute.name, List.of())));
                variables.put("created", false);
                variables.put("changed", new java.util.LinkedHashSet<>(names));
                String failure = "The updated expression of " + c.midPointName + "/" + attribute.name
                        + " failed for " + object.name;
                put(object, attribute, evaluate(attribute.updateExpression, variables, failure), failure);
            } else if (attribute.madeByDirectory && attribute.generateExpression == null && !followed
                    && CHANGE_TIMES.contains(attribute.name)) {
                number = number != 0 ? number : ++issuedByDirectory;
                Object value = directoryValue(attribute, number, now);
                if (value != null) {
                    object.attributes.put(attribute.name, new ArrayList<>(List.of(value)));
                }
            }
        }
    }

    private static boolean sameValues(List<Object> a, List<Object> b) {
        if (a == null || b == null) {
            return a == b;
        }
        return java.util.Arrays.deepEquals(a.toArray(), b.toArray());
    }

    /**
     * The value Active Directory makes of the attribute, in the type the schema declares; null for another type, so
     * that a create never fails for a value nobody asked for.
     */
    private static Object directoryValue(MirrorAttribute attribute, long number, java.time.ZonedDateTime now) {
        Class<?> type = attribute.type;
        switch (attribute.name) {
            case "objectSid":
                long rid = 1000 + number;
                if (type == String.class) {
                    return "S-1-5-21-1004336348-1177238915-682003330-" + rid;
                }
                if (type != byte[].class) {
                    return null;
                }
                // revision 1, five sub-authorities, authority 5 (big endian), sub-authorities (little endian)
                java.nio.ByteBuffer sid = java.nio.ByteBuffer.allocate(28);
                sid.put((byte) 1).put((byte) 5).put(new byte[] {0, 0, 0, 0, 0, 5});
                sid.order(java.nio.ByteOrder.LITTLE_ENDIAN);
                sid.putInt(21).putInt(1004336348).putInt(1177238915).putInt(682003330).putInt((int) rid);
                return sid.array();
            case "objectGUID":
                UUID guid = UUID.randomUUID();
                if (type == String.class) {
                    return guid.toString();
                }
                return type != byte[].class ? null : java.nio.ByteBuffer.allocate(16)
                        .putLong(guid.getMostSignificantBits()).putLong(guid.getLeastSignificantBits()).array();
            case "whenCreated":
            case "whenChanged":
            case "createTimestamp":
            case "modifyTimestamp":
                if (type == java.time.ZonedDateTime.class) {
                    return now;
                }
                if (type == Long.class || type == long.class) {
                    return now.toInstant().toEpochMilli();
                }
                return type != String.class ? null
                        : java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss'.0Z'").format(now);
            case "uSNCreated":
            case "uSNChanged":
                long usn = 10000 + number;
                if (type == String.class) {
                    return Long.toString(usn);
                }
                if (type == Long.class || type == long.class) {
                    return usn;
                }
                if (type == Integer.class || type == int.class) {
                    return (int) usn;
                }
                return type == java.math.BigInteger.class ? java.math.BigInteger.valueOf(usn) : null;
            default:
                return null;
        }
    }

    /** The value as the attribute's type has it: any text of a string, any whole number of a long or an int. */
    private static Object typed(MirrorAttribute attribute, Object value, String failure) {
        if (attribute.type == String.class && value instanceof CharSequence) {
            return value.toString();
        }
        if ((attribute.type == Long.class || attribute.type == long.class) && value instanceof Number) {
            return ((Number) value).longValue();
        }
        if ((attribute.type == Integer.class || attribute.type == int.class) && value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (attribute.type.isInstance(value)) {
            return value;
        }
        throw new IllegalArgumentException(failure + ": the attribute takes " + attribute.type.getSimpleName()
                + ", not " + value.getClass().getSimpleName() + " " + value);
    }

    /** The identifier the class's expression makes for the object being created. */
    private static String issuedUid(MirrorClass c, MirrorObject object) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("name", object.name);
        variables.put("attributes", new LinkedHashMap<>(object.attributes));
        variables.put("now", java.time.Instant.now());
        Object uid = evaluate(c.uidValue, variables, "The identifier expression of " + c.midPointName
                + " failed for " + object.name);
        if (uid == null || uid.toString().isEmpty()) {
            throw new IllegalArgumentException("The identifier expression of " + c.midPointName
                    + " made no identifier for "
                    + object.name);
        }
        return uid.toString();
    }

    public synchronized MirrorObject findByUid(MirrorClass c, String uid) {
        if (!c.generatedUid()) {
            return findByName(c, uid);
        }
        MirrorObject exact = objects.get(c.connIdName).get(uid);
        if (exact != null || !MatchingRule.ignoresCase(c.uidRule)) {
            return exact;
        }
        return objects.get(c.connIdName).values().stream().filter(o -> o.uid.equalsIgnoreCase(uid)).findFirst()
                .orElse(null);
    }

    public synchronized MirrorObject findByName(MirrorClass c, String name) {
        for (MirrorObject o : objects.get(c.connIdName).values()) {
            if (sameName(c, o.name, name)) {
                return o;
            }
        }
        return null;
    }

    /** Renames; if the uid is the name, the uid changes too (returned). References to it follow the rename. */
    public synchronized String rename(MirrorClass c, MirrorObject object, String newName) {
        MirrorObject existing = findByName(c, newName);
        if (existing != null && existing != object) {
            throw new IllegalStateException("Object " + newName + " already exists");
        }
        MirrorObject before = object.copy();
        object.name = newName;
        if (!c.generatedUid()) {
            objects.get(c.connIdName).remove(object.uid);
            object.uid = newName;
            objects.get(c.connIdName).put(object.uid, object);
        }
        for (MirrorLink link : linksTo(c)) {
            String oldReference = link.reference(before);
            String newReference = link.reference(object);
            if (!oldReference.equals(newReference)) {
                forEachReference(link, oldReference, values -> values.replaceAll(
                        v -> refersTo(link, oldReference, v) ? newReference : v));
            }
        }
        return object.uid;
    }

    /** Deletes; references to it are removed. */
    public synchronized boolean delete(MirrorClass c, String uid) {
        MirrorObject object = objects.get(c.connIdName).remove(uid);
        if (object == null) {
            return false;
        }
        for (MirrorLink link : linksTo(c)) {
            String reference = link.reference(object);
            forEachReference(link, reference, values -> values.removeIf(v -> refersTo(link, reference, v)));
        }
        return true;
    }

    public synchronized List<MirrorObject> list(MirrorClass c) {
        return new ArrayList<>(objects.get(c.connIdName).values());
    }

    /**
     * The attributes of an object as the target system shows them: the stored ones plus the computed ones (the
     * holders of the link that refer to this object, referred to the same way).
     */
    public synchronized Map<String, List<Object>> attributes(MirrorClass c, MirrorObject object) {
        Map<String, List<Object>> out = new LinkedHashMap<>();
        object.attributes.forEach((k, v) -> out.put(k, new ArrayList<>(v)));
        c.computed.forEach((attribute, link) -> {
            String reference = link.reference(object);
            List<Object> values = new ArrayList<>();
            for (MirrorObject holder : objects.getOrDefault(link.holderClass, Map.of()).values()) {
                for (Object v : holder.attributes.getOrDefault(link.holderAttribute, List.of())) {
                    if (refersTo(link, reference, v)) {
                        values.add(link.reference(holder));
                        break;
                    }
                }
            }
            if (values.isEmpty()) {
                out.remove(attribute);
            } else {
                out.put(attribute, values);
            }
        });
        return out;
    }

    /** Deep copy of the definitions and content, for snapshots. */
    public synchronized Snapshot capture() {
        Map<String, Map<String, MirrorObject>> copy = new LinkedHashMap<>();
        objects.forEach((c, byUid) -> {
            Map<String, MirrorObject> objectsCopy = new LinkedHashMap<>();
            byUid.forEach((uid, o) -> objectsCopy.put(uid, o.copy()));
            copy.put(c, objectsCopy);
        });
        return new Snapshot(new LinkedHashMap<>(classes), references, caseInsensitiveNames,
                scriptsFail, copy, issuedByDirectory);
    }

    /**
     * The objects (not the definitions) as a serializable value, with the live synchronization token counter, for the
     * deployment cache; fails when a value is not serializable.
     */
    public synchronized java.io.Serializable persistentObjects() {
        java.util.HashMap<String, Object> out = new java.util.HashMap<>();
        LinkedHashMap<String, LinkedHashMap<String, MirrorObject>> copy = new LinkedHashMap<>();
        objects.forEach((c, byUid) -> {
            LinkedHashMap<String, MirrorObject> objectsCopy = new LinkedHashMap<>();
            byUid.forEach((uid, o) -> objectsCopy.put(uid, o.copy()));
            copy.put(c, objectsCopy);
        });
        out.put("objects", copy);
        out.put("tokens", TOKENS.get());
        out.put("issuedByDirectory", issuedByDirectory);
        return out;
    }

    /** Back to {@link #persistentObjects()} of the same definitions (in another JVM). */
    @SuppressWarnings("unchecked")
    public synchronized void restorePersistentObjects(java.io.Serializable state) {
        java.util.Map<String, Object> in = (java.util.Map<String, Object>) state;
        Map<String, Map<String, MirrorObject>> saved = (Map<String, Map<String, MirrorObject>>) in.get("objects");
        objects.values().forEach(Map::clear);
        saved.forEach((c, byUid) -> {
            Map<String, MirrorObject> restored = objects.computeIfAbsent(c, k -> new LinkedHashMap<>());
            byUid.forEach((uid, o) -> restored.put(uid, o.copy()));
        });
        issuedByDirectory = (Long) in.getOrDefault("issuedByDirectory", 0L);
        // a token in the restored database must not be given out again
        TOKENS.accumulateAndGet((Integer) in.get("tokens"), Math::max);
    }

    /** Back to a snapshot; null means no content (the definitions stay). */
    public synchronized void restore(Snapshot snapshot) {
        if (snapshot == null) {
            objects.values().forEach(Map::clear);
            scriptsFail = false;
            issuedByDirectory = 0;
            return;
        }
        classes.clear();
        classes.putAll(snapshot.classes);
        references = snapshot.references;
        caseInsensitiveNames = snapshot.caseInsensitiveNames;
        scriptsFail = snapshot.scriptsFail;
        issuedByDirectory = snapshot.issuedByDirectory;
        objects.clear();
        snapshot.objects.forEach((c, byUid) -> {
            Map<String, MirrorObject> restored = new LinkedHashMap<>();
            byUid.forEach((uid, o) -> restored.put(uid, o.copy()));
            objects.put(c, restored);
        });
    }

    /** A change live synchronization reports: the object as it is now, or (a deletion) as it was. */
    public static final class Change {
        public final MirrorClass objectClass;
        public final MirrorObject object;
        public final boolean created;
        public final boolean deleted;

        Change(MirrorClass objectClass, MirrorObject object, boolean created, boolean deleted) {
            this.objectClass = objectClass;
            this.object = object;
            this.created = created;
            this.deleted = deleted;
        }
    }

    /** A new live synchronization token: the stored objects at this moment. */
    public synchronized int syncPoint() {
        int token = TOKENS.incrementAndGet();
        Map<String, Map<String, MirrorObject>> copy = new LinkedHashMap<>();
        objects.forEach((c, byUid) -> {
            Map<String, MirrorObject> objectsCopy = new LinkedHashMap<>();
            byUid.forEach((uid, o) -> objectsCopy.put(uid, o.copy()));
            copy.put(c, objectsCopy);
        });
        syncPoints.put(token, copy);
        return token;
    }

    /**
     * The changes of the class's stored objects since the token, as the CSV connector finds them comparing the file
     * with its copy: objects added, objects whose name, status, password or stored attributes differ, then objects
     * deleted (a rename that changes the uid is a deletion and an addition). Null if the token is unknown.
     */
    public synchronized List<Change> changesSince(int token, MirrorClass c) {
        Map<String, Map<String, MirrorObject>> point = syncPoints.get(token);
        if (point == null) {
            return null;
        }
        Map<String, MirrorObject> before = point.getOrDefault(c.connIdName, Map.of());
        Map<String, MirrorObject> now = objects.getOrDefault(c.connIdName, Map.of());
        List<Change> changes = new ArrayList<>();
        now.forEach((uid, o) -> {
            MirrorObject old = before.get(uid);
            if (old == null || !old.sameContent(o)) {
                changes.add(new Change(c, o.copy(), old == null, false));
            }
        });
        before.forEach((uid, o) -> {
            if (!now.containsKey(uid)) {
                changes.add(new Change(c, o.copy(), false, true));
            }
        });
        return changes;
    }

    /** Whether the names of the class's objects match regardless of case. */
    public synchronized boolean namesIgnoreCase(MirrorClass c) {
        return caseInsensitiveNames || MatchingRule.ignoresCase(c.nameRule);
    }

    /** Whether two names of objects of the class are the same name. */
    public synchronized boolean sameName(MirrorClass c, String a, Object b) {
        return namesIgnoreCase(c) ? a.equalsIgnoreCase(String.valueOf(b)) : a.equals(String.valueOf(b));
    }

    /** Whether a value of the link's holder attribute is the reference. */
    private boolean refersTo(MirrorLink link, String reference, Object value) {
        boolean byName = !link.byUid || !classes.get(link.valueClass).generatedUid();
        MirrorClass target = classes.get(link.valueClass);
        if (byName) {
            return sameName(target, reference, value);
        }
        return MatchingRule.ignoresCase(target.uidRule) ? reference.equalsIgnoreCase(String.valueOf(value))
                : reference.equals(String.valueOf(value));
    }

    /** The links kept valid when objects of the class are renamed or deleted. */
    private List<MirrorLink> linksTo(MirrorClass c) {
        List<MirrorLink> out = new ArrayList<>();
        for (MirrorLink link : references) {
            if (link.keptValid && link.valueClass.equals(c.connIdName)) {
                out.add(link);
            }
        }
        return out;
    }

    /** Calls {@code change} on every holder attribute of the link that contains the reference. */
    private void forEachReference(MirrorLink link, String reference, Consumer<List<Object>> change) {
        for (MirrorObject holder : objects.getOrDefault(link.holderClass, Map.of()).values()) {
            List<Object> values = holder.attributes.get(link.holderAttribute);
            if (values != null && values.stream().anyMatch(v -> refersTo(link, reference, v))) {
                MirrorObject before = holder.copy();
                change.accept(values);
                if (values.isEmpty()) {
                    holder.attributes.remove(link.holderAttribute);
                }
                changed(classes.get(link.holderClass), before, holder, true);
            }
        }
    }
}
