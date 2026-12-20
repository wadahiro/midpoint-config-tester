package com.github.wadahiro.midpoint.tester.internal;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.evolveum.midpoint.prism.PrismObject;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.none;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * The parse of the repository's objects, shared. midPoint reads an object by parsing the text it stored (4.0: XML; the
 * newer lines: JSON), and a test run reads the same object text again and again: after every reset the rows are those of
 * the snapshot, and within a test the same objects are read repeatedly. The parse of such a text is kept (a private
 * master of the parsed object, never handed out) and every read of the same text gets a clone of it: a clone costs a
 * tenth of a parse. The SQL still runs, so what is read is never stale; only the parse of identical text is skipped.
 *
 * <p>Only on the line whose repository parses XML with {@code parse()} (4.0, the old SQL repository): the newer ones
 * parse JSON into a bean, and a run there reads the same text hardly twice.
 *
 * <p>Only the parse of an object from a string with no given definition, name or type, in the lenient mode the
 * repository reads in, is shared, and a parse that gave warnings is not kept. {@code -Dtester.parseMemo=off} parses
 * every text; {@code verify} parses every text and fails when the result differs from the clone of the master.
 */
public final class ParseMemo {

    private enum Mode { OFF, ON, VERIFY }

    private static final Mode MODE = mode(System.getProperty("tester.parseMemo", "on"));
    /** The text the masters may hold: a part of the heap (a master takes a few times the size of its text). */
    private static final long MAX_CHARS = Runtime.getRuntime().maxMemory() / 64;
    private static final ConcurrentHashMap<String, Object> XML = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> JSON = new ConcurrentHashMap<>();
    private static final AtomicLong CHARS = new AtomicLong();

    private static Field source, language, context, itemDefinition, itemName, typeName, typeClass;
    private static Method isStrict, isCompat, hasWarnings, getData;
    private static Class<?> stringSource;
    private static String unavailable;

    static {
        try {
            Class<?> parser = Class.forName("com.evolveum.midpoint.prism.impl.marshaller.PrismParserImpl");
            source = field(parser, "source");
            language = field(parser, "language");
            context = field(parser, "context");
            itemDefinition = field(parser, "itemDefinition");
            itemName = field(parser, "itemName");
            typeName = field(parser, "typeName");
            typeClass = field(parser, "typeClass");
            Class<?> parsing = Class.forName("com.evolveum.midpoint.prism.ParsingContext");
            isStrict = parsing.getMethod("isStrict");
            isCompat = parsing.getMethod("isCompat");
            hasWarnings = parsing.getMethod("hasWarnings");
            stringSource = Class.forName("com.evolveum.midpoint.prism.ParserStringSource");
            getData = stringSource.getMethod("getData");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            unavailable = e.toString();
        }
    }

    private ParseMemo() {
    }

    private static Mode mode(String value) {
        switch (value.toLowerCase(java.util.Locale.ROOT)) {
            case "off":
                return Mode.OFF;
            case "verify":
                return Mode.VERIFY;
            default:
                return Mode.ON;
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** The text of a plain parse of an object that may be shared, else null. */
    private static String text(Object parser) {
        try {
            Object from = source.get(parser);
            if (!stringSource.isInstance(from) || itemDefinition.get(parser) != null || itemName.get(parser) != null
                    || typeName.get(parser) != null || typeClass.get(parser) != null) {
                return null;
            }
            Object parsing = context.get(parser);
            if ((Boolean) isStrict.invoke(parsing) || !(Boolean) isCompat.invoke(parsing)) {
                return null;
            }
            return (String) getData.invoke(from);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static ConcurrentHashMap<String, Object> masters(Object parser) throws IllegalAccessException {
        Object lang = language.get(parser);
        return "xml".equals(lang) ? XML : "json".equals(lang) ? JSON : null;
    }

    /** The clone of the master of the text the parser reads, or null (parse it). Called by the advice. */
    public static Object lookup(Object parser) {
        if (MODE != Mode.ON || unavailable != null) {
            return null;
        }
        try {
            String text = text(parser);
            ConcurrentHashMap<String, Object> masters = text != null ? masters(parser) : null;
            Object master = masters != null ? masters.get(text) : null;
            if (master == null) {
                Timing.count("parseMemo.miss");
                return null;
            }
            Timing.count("parseMemo.hit");
            return ((PrismObject<?>) master).clone();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * What the parse gives: the clone of the master that was used, else the parsed object (kept as a master, a clone
     * of it, once it is parsed). Called by the advice.
     */
    public static Object after(Object parser, Object hit, Object parsed) {
        if (hit != null) {
            return hit;
        }
        if (MODE == Mode.OFF || unavailable != null || !(parsed instanceof PrismObject)) {
            return parsed;
        }
        Object master = null;
        try {
            String text = text(parser);
            ConcurrentHashMap<String, Object> masters = text != null ? masters(parser) : null;
            if (masters == null || (Boolean) hasWarnings.invoke(context.get(parser))) {
                return parsed;
            }
            master = masters.get(text);
            if (master == null && CHARS.get() + text.length() <= MAX_CHARS) {
                masters.put(text, ((PrismObject<?>) parsed).clone());
                CHARS.addAndGet(text.length());
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // not shared
            return parsed;
        }
        if (master != null && MODE == Mode.VERIFY) {
            // outside the try: a difference fails the parse
            verify((PrismObject<?>) master, (PrismObject<?>) parsed);
            Timing.count("parseMemo.verified");
        }
        return parsed;
    }

    private static void verify(PrismObject<?> master, PrismObject<?> parsed) {
        String fromMaster = normalize(serialize(master.clone()));
        String fromText = normalize(serialize(parsed));
        if (!fromMaster.equals(fromText)) {
            throw new IllegalStateException("tester.parseMemo=verify: the clone of the kept parse differs from the parse"
                    + " of the same text:\n--- clone\n" + fromMaster + "\n--- parse\n" + fromText);
        }
    }

    /**
     * The same object, whatever the serializer chose for the namespaces: it numbers the prefixes it makes up
     * ({@code qn312}) at random, and an embedded DOM element (a resource's schema) of a clone declares the namespaces
     * in scope that the parsed one leaves to its parent.
     */
    private static String normalize(String text) {
        return text.replaceAll(" xmlns(:\\w+)?=\"[^\"]*\"", "").replaceAll("\\bqn\\d+:", "qn:").trim();
    }

    private static String serialize(PrismObject<?> object) {
        try {
            // the object's own context (4.0, 4.4), else the global one
            Object prism;
            try {
                prism = object.getClass().getMethod("getPrismContext").invoke(object);
            } catch (NoSuchMethodException e) {
                prism = Class.forName("com.evolveum.midpoint.prism.PrismContext").getMethod("get").invoke(null);
            }
            Object serializer = prism.getClass().getMethod("xmlSerializer").invoke(prism);
            Method serialize = null;
            for (Method m : serializer.getClass().getMethods()) {
                if (m.getName().equals("serialize") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isAssignableFrom(PrismObject.class)) {
                    serialize = m;
                    break;
                }
            }
            return String.valueOf(serialize.invoke(serializer, object));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return object.debugDump();
        }
    }

    /** Instruments midPoint's parser; null on success, else why not. */
    static String install(Instrumentation instrumentation) {
        if (MODE == Mode.OFF) {
            return null;
        }
        if (unavailable != null) {
            return "The parse of the repository's objects is not shared: " + unavailable;
        }
        try {
            Class.forName("com.evolveum.midpoint.repo.sql.helpers.ObjectRetriever", false,
                    ParseMemo.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            // the newer lines' repository reads its JSON with parseRealValue (a bean, not an object), and the same
            // text is hardly read twice in a run there: nothing to share
            return null;
        }
        List<Throwable> errors = new ArrayList<>();
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(AgentBuilder.InitializationStrategy.NoOp.INSTANCE)
                .with(AgentBuilder.TypeStrategy.Default.REDEFINE)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String typeName, ClassLoader loader, net.bytebuddy.utility.JavaModule module,
                            boolean loaded, Throwable throwable) {
                        errors.add(throwable);
                    }
                })
                .ignore(none())
                .type(named("com.evolveum.midpoint.prism.impl.marshaller.PrismParserImplNoIO"))
                .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(ParseAdvice.class)
                        .on(named("parse").and(takesArguments(0)))))
                .installOn(instrumentation);
        return errors.isEmpty() ? null : "Cannot instrument midPoint's parser: " + errors.get(0);
    }

    static final class ParseAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static Object enter(@Advice.This Object parser) {
            return ParseMemo.lookup(parser);
        }

        @Advice.OnMethodExit
        static void exit(@Advice.This Object parser, @Advice.Enter Object hit,
                @Advice.Return(readOnly = false, typing = net.bytebuddy.implementation.bytecode.assign.Assigner.Typing.DYNAMIC)
                Object result) {
            result = ParseMemo.after(parser, hit, result);
        }
    }
}
