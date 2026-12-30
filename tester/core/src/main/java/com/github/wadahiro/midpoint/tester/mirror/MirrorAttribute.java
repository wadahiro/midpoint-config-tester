package com.github.wadahiro.midpoint.tester.mirror;

/** One attribute of a mirrored object class, as the real connector declares it. */
public final class MirrorAttribute {

    public final String name;
    public final Class<?> type;
    public final boolean multiValued;
    public final boolean readable;
    public final boolean creatable;
    public final boolean updatable;
    /**
     * For values {@code key<separator>value} the target system keeps one per key (a map, like Guacamole's connection
     * parameters): a value added replaces the value of its key, a value removed removes its key. Null: plain values.
     */
    public final String keySeparator;
    /**
     * The Groovy expression that makes the values the target system keeps when they are written (see
     * {@code ResourceOptions.store}), or null.
     */
    public final String storeExpression;
    /** The Groovy expression that makes the value when an object is created without one, or null. */
    public final String generateExpression;
    /**
     * Whether Active Directory makes the value on create ({@code objectSid}, {@code objectGUID}, {@code whenCreated},
     * {@code uSNCreated}), when nothing else gives it.
     */
    public final boolean madeByDirectory;
    /** The Groovy expression that makes the value on create and on every change, or null. */
    public final String updateExpression;
    /** Or null: values compare as they are. */
    public final MatchingRule matchingRule;

    public MirrorAttribute(String name, Class<?> type, boolean multiValued, boolean readable, boolean creatable,
            boolean updatable) {
        this(name, type, multiValued, readable, creatable, updatable, null, null, null, null, false, null);
    }

    private MirrorAttribute(String name, Class<?> type, boolean multiValued, boolean readable, boolean creatable,
            boolean updatable, String keySeparator, String storeExpression, MatchingRule matchingRule,
            String generateExpression, boolean madeByDirectory, String updateExpression) {
        this.updateExpression = updateExpression;
        this.madeByDirectory = madeByDirectory;
        this.generateExpression = generateExpression;
        this.matchingRule = matchingRule;
        this.keySeparator = keySeparator;
        this.storeExpression = storeExpression;
        this.name = name;
        this.type = type;
        this.multiValued = multiValued;
        this.readable = readable;
        this.creatable = creatable;
        this.updatable = updatable;
    }

    /** This attribute, multi-valued, with one value per key (see {@link #keySeparator}). */
    public MirrorAttribute withKeySeparator(String separator) {
        return new MirrorAttribute(name, type, true, readable, creatable, updatable, separator, null, matchingRule,
                generateExpression, madeByDirectory, updateExpression);
    }

    /** This attribute, multi-valued, whose kept values the expression makes (see {@link #storeExpression}). */
    public MirrorAttribute withStoreExpression(String expression) {
        return new MirrorAttribute(name, type, true, readable, creatable, updatable, null, expression, matchingRule,
                generateExpression, madeByDirectory, updateExpression);
    }

    /** This attribute, made by the expression on create (see {@link #generateExpression}). */
    public MirrorAttribute withGenerateExpression(String expression) {
        return new MirrorAttribute(name, type, multiValued, readable, creatable, updatable, keySeparator,
                storeExpression, matchingRule, expression, madeByDirectory, updateExpression);
    }

    /** This attribute, made by the directory on create (see {@link #madeByDirectory}). */
    public MirrorAttribute asMadeByDirectory() {
        return new MirrorAttribute(name, type, multiValued, readable, creatable, updatable, keySeparator,
                storeExpression, matchingRule, generateExpression, true, updateExpression);
    }

    /** This attribute, made by the expression on create and on every change (see {@link #updateExpression}). */
    public MirrorAttribute withUpdateExpression(String expression) {
        return new MirrorAttribute(name, type, multiValued, readable, creatable, updatable, keySeparator,
                storeExpression, matchingRule, generateExpression, madeByDirectory, expression);
    }

    public MirrorAttribute withMatchingRule(MatchingRule rule) {
        return new MirrorAttribute(name, type, multiValued, readable, creatable, updatable, keySeparator,
                storeExpression, rule, generateExpression, madeByDirectory, updateExpression);
    }

    /** The key of the value, or null if the attribute has no keys or the value no separator. */
    public String keyOf(Object value) {
        if (keySeparator == null || !(value instanceof String)) {
            return null;
        }
        int at = ((String) value).indexOf(keySeparator);
        return at < 0 ? null : ((String) value).substring(0, at);
    }
}
