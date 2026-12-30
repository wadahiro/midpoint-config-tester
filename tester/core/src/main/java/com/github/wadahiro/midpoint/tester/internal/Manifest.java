package com.github.wadahiro.midpoint.tester.internal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.yaml.snakeyaml.Yaml;

import com.github.wadahiro.midpoint.tester.ResourceOptions;

/**
 * The manifest of a deployment ({@code midpoint-config-tester.yaml}): which directories hold the post-initial objects,
 * what changes per line, and what the tester puts in place of the target systems, the mail servers and the file
 * system. Paths are relative to the manifest's directory. Unknown keys fail the load (a typo must not be ignored).
 *
 * <pre>
 * config:
 *   dirs: [post-initial-objects]          # layered: a later directory replaces the same relative path
 *   exclude: ["tasks/900-*.xml"]          # globs on the path relative to a config directory
 *   properties: { ldapBase: dc=example,dc=com }   # {{ldapBase}} in the files
 *   replace: { "@MAIL_HOST@": smtp.example.com }   # text replaced as is, as a deployment script's sed does
 *   overlays:
 *     "4.0": { dirs: [overlays/4.0], remove: [tasks/050-old.xml] }
 *   schema: schema                        # extension XSDs (midPoint's schema directory)
 *   localization: localization            # midPoint's localization directory: Midpoint.properties, Midpoint_ja...
 * targets:                                # by resource name; any other resource is a mirror
 *   HR:   { connector: csv, initialData: initial-data/hr.csv }   # the target system's content at the start
 *   LDAP: { connector: ldap, initialData: initial-data/directory.ldif, referentialIntegrity: true }
 *   CRM:  { connector: mirror, namingAttribute: login, attributes: { AccountObjectClass: [category] } }
 *   DIR:  { connector: real, system: com.example.TestDirectory, properties: { host: localhost } }   # experimental
 *   SCIM: { namingAttribute: { User: userName, Group: displayName } }   # by object class
 *   AD:   { schema: schema/ad.xml }   # the stored <schema>, exported from a midPoint connected to the real one
 * mail: { redirect: true }
 * http: { redirect: ["https://hooks.example.com"] }   # URL prefixes the tester stands in for (HttpStandIn)
 * files: { map: [/opt/midpoint/var], initial: { /opt/midpoint/var: files/var } }   # initial: the directory's tree
 * names: { package: com.example.idm.names }   # typed names generated from the configuration (NamesGenerator)
 * timeZone: Asia/Tokyo                    # the midPoint server's; checked against tester.timeZone, the JVM's
 * </pre>
 */
public final class Manifest {

    /** The files that replace, add or remove files of the config directories on one line. */
    public static final class Overlay {
        public final List<Path> dirs;
        public final List<String> remove;

        Overlay(List<Path> dirs, List<String> remove) {
            this.dirs = dirs;
            this.remove = remove;
        }
    }

    /** What stands in for the system behind a resource. */
    public static final class Target {
        public final String resource;
        /** {@code mirror}, {@code csv}, {@code ldap} or {@code real}. */
        public final String connector;
        /** The file the target system starts with (a CSV file, an LDIF), or null. */
        public final Path initialData;
        /** The files whose header lines {@code attributes} takes names from. */
        public final List<Path> headerFiles;
        public final ResourceOptions options;

        Target(String resource, String connector, Path initialData, List<Path> headerFiles, ResourceOptions options) {
            this.resource = resource;
            this.connector = connector;
            this.initialData = initialData;
            this.headerFiles = List.copyOf(headerFiles);
            this.options = options;
        }
    }

    /**
     * A later stage of the configuration ({@code config.then}): its dirs, and how they are imported: as midPoint's
     * post-initial import does (raw on 4.0), or with full processing, as the GUI import does by default (object
     * templates, metaroles, provisioning), e.g. objects an operator imports by hand after the deployment.
     */
    public static final class Stage {
        public final List<Path> dirs;
        public final boolean fullProcessing;

        Stage(List<Path> dirs, boolean fullProcessing) {
            this.dirs = dirs;
            this.fullProcessing = fullProcessing;
        }
    }

    public final Path file;
    public final Path dir;
    public final List<Path> configDirs;
    /** The later stages ({@code config.then}), imported after the stages before it. */
    public final List<Stage> laterStages;
    public final List<String> exclude;
    public final Map<String, String> properties;
    /** Texts of the files replaced as they are ({@code config.replace}), in the manifest's order. */
    public final Map<String, String> replace;
    public final Map<String, Overlay> overlays;
    public final Path schema;
    /** The deployment's message bundles ({@code <midpoint.home>/localization}), or null. */
    public final Path localization;
    public final Map<String, Target> targets;
    public final boolean mailRedirect;
    /** URL prefixes of HTTP services the tester stands in for ({@code http.redirect}). */
    public final List<String> httpRedirect;
    /** midPoint's constants ({@code <constants>} of its config.xml: {@code <const>}, {@code midpoint.getConst}). */
    public final Map<String, String> constants;
    /** Stand-in databases ({@code databases.<name>.init}: SQL files, relative to the manifest). */
    public final Map<String, List<Path>> databases;
    /**
     * The deployment's own DDL on midPoint's repository ({@code repository.ddl}: SQL files, relative to the manifest),
     * run in order after the line's schema, before the post-initial import: indexes, constraints, tables of its own.
     */
    public final List<Path> repositoryDdl;
    /** Environment variables of the scripts ({@code environment}; {@code ${database.<name>.url}} and {@code .user}). */
    public final Map<String, String> environment;
    /** Loggers captured besides the scripts' ({@code logs.capture}: a custom library's package, for {@code s.logs()}). */
    public final List<String> logCapture;
    /** Hosts of other machines the test JVM may connect to ({@code network.allow}; none by default). */
    public final List<String> networkAllow;
    public final List<String> mappedDirectories;
    /**
     * Mapped directory -> a directory of the repository whose tree it holds when the deployment is loaded (files, and
     * directories kept by a {@code .gitkeep}).
     */
    public final Map<String, Path> initialFiles;
    /** {@code names.package}: the package of the generated names ({@code NamesGenerator}); null: none generated. */
    public final String namesPackage;
    /**
     * {@code timeZone}: the time zone the deployment's midPoint server runs in, or null; the JVM's comes from
     * {@code tester.timeZone}, and a load fails on another one.
     */
    public final java.time.ZoneId timeZone;

    private Manifest(Path file, Map<String, Object> yaml) {
        this.file = file;
        this.dir = file.getParent();
        if (yaml.containsKey("tasks")) {
            throw invalid("tasks: removed, delete it (the recurring tasks are always held: they run only when a test"
                    + " runs them)");
        }
        check(yaml, "", Set.of("config", "targets", "constants", "databases", "repository", "environment", "mail", "http", "network", "logs", "files",
                "names", "timeZone"));
        Map<String, Object> config = map(yaml.get("config"), "config");
        check(config, "config.", Set.of("dirs", "then", "exclude", "properties", "replace", "overlays", "schema",
                "localization"));
        configDirs = paths(config.get("dirs"), "config.dirs");
        if (configDirs.isEmpty()) {
            throw invalid("config.dirs: at least one directory of post-initial objects is needed");
        }
        for (Path d : configDirs) {
            if (!Files.isDirectory(d)) {
                throw invalid("config.dirs: " + d + " is not a directory");
            }
        }
        List<Stage> later = new ArrayList<>();
        Object then = config.get("then");
        if (then != null && !(then instanceof List)) {
            throw invalid("config.then: a list of stages ({ dirs: [...] })");
        }
        if (then != null) {
            List<?> stages = (List<?>) then;
            for (int i = 0; i < stages.size(); i++) {
                String where = "config.then[" + i + "]";
                Map<String, Object> stage = map(stages.get(i), where);
                check(stage, where + ".", Set.of("dirs", "processing"));
                List<Path> dirs = paths(stage.get("dirs"), where + ".dirs");
                if (dirs.isEmpty()) {
                    throw invalid(where + ".dirs: at least one directory");
                }
                for (Path d : dirs) {
                    if (!Files.isDirectory(d)) {
                        throw invalid(where + ".dirs: " + d + " is not a directory");
                    }
                }
                Object processing = stage.getOrDefault("processing", "post-initial");
                if (!"post-initial".equals(processing) && !"full".equals(processing)) {
                    throw invalid(where + ".processing: post-initial or full, not " + processing);
                }
                later.add(new Stage(Collections.unmodifiableList(dirs), "full".equals(processing)));
            }
        }
        laterStages = Collections.unmodifiableList(later);
        exclude = strings(config.get("exclude"), "config.exclude");
        Map<String, String> props = new LinkedHashMap<>();
        map(config.get("properties"), "config.properties").forEach((k, v) -> props.put(k, v == null ? "" : v.toString()));
        properties = Collections.unmodifiableMap(props);
        Map<String, String> texts = new LinkedHashMap<>();
        map(config.get("replace"), "config.replace").forEach((k, v) -> {
            if (k.isEmpty()) {
                throw invalid("config.replace: an empty text cannot be replaced");
            }
            texts.put(k, v == null ? "" : v.toString());
        });
        replace = Collections.unmodifiableMap(texts);
        Map<String, Overlay> ov = new LinkedHashMap<>();
        map(config.get("overlays"), "config.overlays").forEach((line, value) -> {
            String where = "config.overlays." + line;
            Map<String, Object> overlay = map(value, where);
            check(overlay, where + ".", Set.of("dirs", "remove"));
            List<Path> dirs = paths(overlay.get("dirs"), where + ".dirs");
            for (Path d : dirs) {
                if (!Files.isDirectory(d)) {
                    throw invalid(where + ".dirs: " + d + " is not a directory");
                }
            }
            ov.put(line, new Overlay(dirs, strings(overlay.get("remove"), where + ".remove")));
        });
        overlays = Collections.unmodifiableMap(ov);
        schema = config.get("schema") != null ? dir.resolve(config.get("schema").toString()).normalize() : null;
        localization = config.get("localization") != null
                ? dir.resolve(config.get("localization").toString()).normalize() : null;

        Map<String, Target> t = new LinkedHashMap<>();
        map(yaml.get("targets"), "targets").forEach((resource, value) -> t.put(resource, target(resource, value)));
        targets = Collections.unmodifiableMap(t);

        Map<String, String> c = new LinkedHashMap<>();
        map(yaml.get("constants"), "constants").forEach((name, value) -> {
            if (value == null || value instanceof Map || value instanceof List) {
                throw invalid("constants." + name + ": a value");
            }
            c.put(name, value.toString());
        });
        constants = Collections.unmodifiableMap(c);

        Map<String, List<Path>> dbs = new LinkedHashMap<>();
        map(yaml.get("databases"), "databases").forEach((name, value) -> {
            Map<String, Object> db = map(value, "databases." + name);
            check(db, "databases." + name + ".", Set.of("init"));
            List<Path> init = new ArrayList<>();
            for (String script : strings(db.get("init"), "databases." + name + ".init")) {
                Path path = dir.resolve(script).normalize();
                if (!Files.isRegularFile(path)) {
                    throw invalid("databases." + name + ".init: no file " + path);
                }
                init.add(path);
            }
            dbs.put(name, init);
        });
        databases = Collections.unmodifiableMap(dbs);

        Map<String, Object> repository = map(yaml.get("repository"), "repository");
        check(repository, "repository.", Set.of("ddl"));
        List<Path> ddl = new ArrayList<>();
        for (String script : strings(repository.get("ddl"), "repository.ddl")) {
            Path path = dir.resolve(script).normalize();
            if (!Files.isRegularFile(path)) {
                throw invalid("repository.ddl: no file " + path);
            }
            ddl.add(path);
        }
        repositoryDdl = Collections.unmodifiableList(ddl);
        Map<String, String> env = new LinkedHashMap<>();
        map(yaml.get("environment"), "environment").forEach((name, value) -> {
            if (value == null || value instanceof Map || value instanceof List) {
                throw invalid("environment." + name + ": a value");
            }
            env.put(name, value.toString());
        });
        environment = Collections.unmodifiableMap(env);

        Map<String, Object> mail = map(yaml.get("mail"), "mail");
        check(mail, "mail.", Set.of("redirect"));
        mailRedirect = bool(mail.get("redirect"), "mail.redirect", true);
        Map<String, Object> http = map(yaml.get("http"), "http");
        check(http, "http.", Set.of("redirect"));
        httpRedirect = strings(http.get("redirect"), "http.redirect");
        for (String prefix : httpRedirect) {
            if (!prefix.matches("(?i)https?://[^/\\s]+.*")) {
                throw invalid("http.redirect: a URL prefix with a scheme and a host, not " + prefix);
            }
        }

        Map<String, Object> network = map(yaml.get("network"), "network");
        check(network, "network.", Set.of("allow"));
        networkAllow = strings(network.get("allow"), "network.allow");

        Map<String, Object> logs = map(yaml.get("logs"), "logs");
        check(logs, "logs.", Set.of("capture"));
        logCapture = strings(logs.get("capture"), "logs.capture");

        Map<String, Object> files = map(yaml.get("files"), "files");
        check(files, "files.", Set.of("map", "initial"));
        List<String> mapped = new ArrayList<>(strings(files.get("map"), "files.map"));
        Map<String, Path> initial = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : map(files.get("initial"), "files.initial").entrySet()) {
            Path tree = dir.resolve(String.valueOf(e.getValue())).normalize();
            if (!Files.isDirectory(tree)) {
                throw invalid("files.initial." + e.getKey() + ": no directory " + tree);
            }
            initial.put(e.getKey(), tree);
            if (!mapped.contains(e.getKey())) {
                mapped.add(e.getKey());
            }
        }
        mappedDirectories = List.copyOf(mapped);
        initialFiles = java.util.Collections.unmodifiableMap(initial);

        Map<String, Object> names = map(yaml.get("names"), "names");
        check(names, "names.", Set.of("package"));
        Object pkg = names.get("package");
        if (pkg != null && !pkg.toString().matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*")) {
            throw invalid("names.package: a Java package name, not " + pkg);
        }
        namesPackage = pkg == null ? null : pkg.toString();

        Object zone = yaml.get("timeZone");
        if (zone == null) {
            timeZone = null;
        } else {
            try {
                timeZone = java.time.ZoneId.of(zone.toString().trim());
            } catch (java.time.DateTimeException e) {
                throw invalid("timeZone: a time zone (an IANA ID, e.g. Asia/Tokyo), not " + zone);
            }
        }
    }

    /** Reads and checks the manifest. */
    public static Manifest read(Path file) {
        Path absolute = file.toAbsolutePath().normalize();
        if (!Files.isRegularFile(absolute)) {
            throw new IllegalArgumentException("No manifest " + absolute);
        }
        Object yaml;
        try (Reader reader = Files.newBufferedReader(absolute, StandardCharsets.UTF_8)) {
            yaml = new Yaml().load(reader);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read the manifest " + absolute, e);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(absolute + ": not valid YAML: " + e.getMessage(), e);
        }
        try {
            return new Manifest(absolute, map(yaml, "the manifest"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(absolute + ": " + e.getMessage(), e);
        }
    }

    /** The overlay of the line (exact match, e.g. {@code "4.0"}), or null. */
    public Overlay overlay(String line) {
        return overlays.get(line);
    }

    /**
     * The files of the deployment on the line, by relative path ({@code /}-separated): the layered config dirs with
     * the excludes, then the line's overlay (null: no overlay, the files every line without one gets). Fails when the
     * overlay removes a file the config dirs do not have.
     */
    public Map<String, Path> sources(String line) {
        Map<String, Path> sources = layered(configDirs);
        Overlay overlay = line != null ? overlay(line) : null;
        if (overlay != null) {
            for (Path d : overlay.dirs) {
                for (Path f : walk(d)) {
                    sources.put(slashed(d.relativize(f)), f);
                }
            }
            for (String removed : overlay.remove) {
                if (sources.remove(removed) == null) {
                    throw invalid("config.overlays." + line + ".remove: no file " + removed
                            + " in the config directories");
                }
            }
        }
        return sources;
    }

    /**
     * The files of each later stage ({@code config.then}) by relative path, in the stages' order: the stage's dirs
     * layered with the excludes (no overlay).
     */
    public List<Map<String, Path>> laterSources() {
        List<Map<String, Path>> stages = new ArrayList<>();
        for (Stage stage : laterStages) {
            stages.add(layered(stage.dirs));
        }
        return stages;
    }

    /** The files of the dirs by relative path, a later dir's file over an earlier one's, without the excluded ones. */
    private Map<String, Path> layered(List<Path> dirs) {
        List<java.nio.file.PathMatcher> matchers = new ArrayList<>();
        for (String glob : exclude) {
            matchers.add(java.nio.file.FileSystems.getDefault().getPathMatcher("glob:" + glob));
        }
        Map<String, Path> sources = new java.util.TreeMap<>();
        for (Path d : dirs) {
            for (Path f : walk(d)) {
                Path relative = d.relativize(f);
                if (matchers.stream().noneMatch(m -> m.matches(relative))) {
                    sources.put(slashed(relative), f);
                }
            }
        }
        return sources;
    }

    private static List<Path> walk(Path d) {
        try (java.util.stream.Stream<Path> files = Files.walk(d)) {
            return files.filter(Files::isRegularFile).sorted().collect(java.util.stream.Collectors.toList());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("Cannot read " + d, e);
        }
    }

    private static String slashed(Path path) {
        return path.toString().replace(java.io.File.separatorChar, '/');
    }

    private Target target(String resource, Object value) {
        String where = "targets." + resource;
        Map<String, Object> spec = map(value, where);
        check(spec, where + ".", Set.of("connector", "initialData", "schema", "namingAttribute", "identifier", "referentialIntegrity",
                "caseInsensitiveNames", "computed", "attributes", "multiValued", "keyedValues", "store", "generated", "updated",
                "system",
                "properties", "restore"));
        String connector = spec.get("connector") != null ? spec.get("connector").toString() : "mirror";
        if (!Set.of("mirror", "csv", "ldap", "real").contains(connector)) {
            throw invalid(where + ".connector: mirror, csv, ldap or real, not " + connector);
        }
        if (!"real".equals(connector)) {
            for (String key : List.of("system", "properties", "restore")) {
                if (spec.containsKey(key)) {
                    throw invalid(where + "." + key + ": only with connector: real");
                }
            }
        }
        ResourceOptions options = ResourceOptions.defaults();
        if ("real".equals(connector)) {
            options = options.realConnector(realSystem(spec, where), stringMap(spec.get("properties"),
                    where + ".properties"));
        } else if (!"mirror".equals(connector)) {
            options = options.realConnector();
        }
        if (spec.get("schema") != null) {
            // the stored schema of the real resource, exported from a midPoint connected to it
            Path schema = dir.resolve(spec.get("schema").toString()).normalize();
            if (!Files.isRegularFile(schema)) {
                throw invalid(where + ".schema: no file " + schema);
            }
            options = options.schema(schema);
        }
        Object naming = spec.get("namingAttribute");
        if (naming instanceof Map) {
            // { AccountObjectClass: login, GroupObjectClass: displayName }: by object class
            for (Map.Entry<String, Object> e : map(naming, where + ".namingAttribute").entrySet()) {
                options = options.namingAttribute(e.getKey(), String.valueOf(e.getValue()));
            }
        } else if (naming != null) {
            options = options.namingAttribute(naming.toString());
        }
        Object identifier = spec.get("identifier");
        if (identifier instanceof Map && !Set.of("attribute", "value", "existing")
                .containsAll(map(identifier, where + ".identifier").keySet())) {
            // { User: userId, Group: groupId }: by object class
            for (Map.Entry<String, Object> e : map(identifier, where + ".identifier").entrySet()) {
                if (!(e.getValue() instanceof String)) {
                    throw new IllegalArgumentException(where + ".identifier." + e.getKey()
                            + ": the attribute of the class's identifier, not " + e.getValue());
                }
                options = options.classIdentifier(e.getKey(), e.getValue().toString());
            }
        } else if (identifier instanceof Map) {
            Map<String, Object> id = map(identifier, where + ".identifier");
            check(id, where + ".identifier.", Set.of("attribute", "value", "existing"));
            if (id.get("attribute") == null || id.get("value") == null) {
                throw new IllegalArgumentException(where + ".identifier: attribute and value (a Groovy expression)");
            }
            Object existing = id.getOrDefault("existing", "reject");
            if (!"reject".equals(existing) && !"adopt".equals(existing)) {
                throw new IllegalArgumentException(where + ".identifier.existing: reject or adopt, not " + existing);
            }
            options = options.identifier(id.get("attribute").toString(), id.get("value").toString(),
                    "adopt".equals(existing));
        } else if (identifier != null) {
            options = options.identifier(identifier.toString());
        }
        if (spec.get("referentialIntegrity") != null) {
            options = options.referentialIntegrity(
                    bool(spec.get("referentialIntegrity"), where + ".referentialIntegrity", false));
        }
        if (bool(spec.get("caseInsensitiveNames"), where + ".caseInsensitiveNames", false)) {
            options = options.caseInsensitiveNames();
        }
        List<Path> headerFiles = new ArrayList<>();
        if (spec.get("attributes") != null) {
            // { user: [category, ...] }, or { user: { header: users.csv } }: attributes of the mirror's classes that
            // schemaHandling does not name
            for (Map.Entry<String, Object> e : map(spec.get("attributes"), where + ".attributes").entrySet()) {
                String at = where + ".attributes." + e.getKey();
                List<?> names;
                if (e.getValue() instanceof Map) {
                    Map<String, Object> from = map(e.getValue(), at);
                    check(from, at + ".", Set.of("header", "delimiter"));
                    if (from.get("header") == null) {
                        throw invalid(at + ": header (a file whose first line names the columns) is needed");
                    }
                    Path file = dir.resolve(from.get("header").toString()).normalize();
                    names = headerColumns(file, from.get("delimiter"), at);
                    headerFiles.add(file);
                } else {
                    names = list(e.getValue(), at);
                }
                for (Object attribute : names) {
                    options = options.attribute(e.getKey(), attribute.toString());
                }
            }
        }
        if (spec.get("multiValued") != null) {
            // { Connection: [parameters, ...] }: attributes multi-valued on the real resource
            for (Map.Entry<String, Object> e : map(spec.get("multiValued"), where + ".multiValued").entrySet()) {
                for (Object attribute : list(e.getValue(), where + ".multiValued." + e.getKey())) {
                    options = options.multiValued(e.getKey(), attribute.toString());
                }
            }
        }
        if (spec.get("keyedValues") != null) {
            // { Connection: { parameters: "=" } }: key=value values the target system keeps one per key
            for (Map.Entry<String, Object> e : map(spec.get("keyedValues"), where + ".keyedValues").entrySet()) {
                for (Map.Entry<String, Object> a : map(e.getValue(), where + ".keyedValues." + e.getKey()).entrySet()) {
                    options = options.keyedValues(e.getKey(), a.getKey(), String.valueOf(a.getValue()));
                }
            }
        }
        if (spec.get("store") != null) {
            // { Connection: { parameters: "<Groovy of values, add, remove, replace, name>" } }
            for (Map.Entry<String, Object> e : map(spec.get("store"), where + ".store").entrySet()) {
                for (Map.Entry<String, Object> a : map(e.getValue(), where + ".store." + e.getKey()).entrySet()) {
                    options = options.store(e.getKey(), a.getKey(), String.valueOf(a.getValue()));
                }
            }
        }
        if (spec.get("generated") != null) {
            // { user: { objectSid: "<Groovy of name, attributes, uid, now, sequence>" } }
            if (!"mirror".equals(connector)) {
                throw invalid(where + ".generated: only with connector: mirror");
            }
            for (Map.Entry<String, Object> e : map(spec.get("generated"), where + ".generated").entrySet()) {
                for (Map.Entry<String, Object> a : map(e.getValue(), where + ".generated." + e.getKey()).entrySet()) {
                    options = options.generated(e.getKey(), a.getKey(), String.valueOf(a.getValue()));
                }
            }
        }
        if (spec.get("updated") != null) {
            // as generated, on create and on every change, with values, created and changed
            if (!"mirror".equals(connector)) {
                throw invalid(where + ".updated: only with connector: mirror");
            }
            for (Map.Entry<String, Object> e : map(spec.get("updated"), where + ".updated").entrySet()) {
                for (Map.Entry<String, Object> a : map(e.getValue(), where + ".updated." + e.getKey()).entrySet()) {
                    options = options.updated(e.getKey(), a.getKey(), String.valueOf(a.getValue()));
                }
            }
        }
        for (Object c : list(spec.get("computed"), where + ".computed")) {
            Map<String, Object> computed = map(c, where + ".computed");
            check(computed, where + ".computed.", Set.of("attribute", "objectClass", "from"));
            if (computed.get("attribute") == null || computed.get("objectClass") == null
                    || computed.get("from") == null) {
                throw invalid(where + ".computed: attribute, objectClass and from are needed");
            }
            options = options.computed(computed.get("attribute").toString(), computed.get("objectClass").toString(),
                    computed.get("from").toString());
        }
        Path initialData = null;
        if (spec.get("initialData") != null) {
            initialData = dir.resolve(spec.get("initialData").toString()).normalize();
            if (!Files.isRegularFile(initialData)) {
                throw invalid(where + ".initialData: no file " + initialData);
            }
            String name = initialData.getFileName().toString();
            if ("csv".equals(connector) && !name.endsWith(".csv") || "ldap".equals(connector) && !name.endsWith(".ldif")
                    || "mirror".equals(connector)) {
                throw invalid(where + ".initialData: a .csv file for connector csv, an .ldif file for connector"
                        + " ldap (a mirror has no initial data yet)");
            }
        }
        return new Target(resource, connector, initialData, headerFiles, options);
    }

    /**
     * The column names of the first line of a delimited text file (UTF-8). Without a delimiter: tab, semicolon or comma,
     * the first of them the line has.
     */
    private static List<String> headerColumns(Path file, Object delimiter, String where) {
        if (!Files.isRegularFile(file)) {
            throw invalid(where + ".header: no file " + file);
        }
        String line;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            line = reader.readLine();
        } catch (IOException e) {
            throw invalid(where + ".header: cannot read " + file + " as UTF-8: " + e);
        }
        // a byte order mark, as spreadsheets write it
        line = line == null ? "" : line.startsWith("\uFEFF") ? line.substring(1) : line;
        if (line.isBlank()) {
            throw invalid(where + ".header: the first line of " + file + " is empty");
        }
        if (delimiter != null && delimiter.toString().length() != 1) {
            throw invalid(where + ".delimiter: one character, not '" + delimiter + "'");
        }
        String separator = delimiter != null ? delimiter.toString()
                : line.contains("\t") ? "\t" : line.contains(";") ? ";" : ",";
        List<String> out = new ArrayList<>();
        for (String column : line.split(Pattern.quote(separator), -1)) {
            String name = column.trim();
            if (name.length() > 1 && name.startsWith("\"") && name.endsWith("\"")) {
                name = name.substring(1, name.length() - 1);
            }
            if (!name.isEmpty()) {
                out.add(name);
            }
        }
        return out;
    }

    private List<Path> paths(Object value, String where) {
        List<Path> out = new ArrayList<>();
        for (String s : strings(value, where)) {
            out.add(dir.resolve(s).normalize());
        }
        return Collections.unmodifiableList(out);
    }

    private static List<String> strings(Object value, String where) {
        List<String> out = new ArrayList<>();
        for (Object o : list(value, where)) {
            if (o == null) {
                throw invalid(where + ": an empty entry");
            }
            out.add(o.toString());
        }
        return Collections.unmodifiableList(out);
    }

    private static List<?> list(Object value, String where) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List) {
            return (List<?>) value;
        }
        if (value instanceof String) {
            return List.of(value);
        }
        throw invalid(where + ": a list, not " + value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value, String where) {
        if (value == null) {
            return Map.of();
        }
        if (!(value instanceof Map)) {
            throw invalid(where + ": a mapping, not " + value);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        ((Map<Object, Object>) value).forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private static boolean bool(Object value, String where, boolean defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        throw invalid(where + ": true or false, not " + value);
    }

    private static void check(Map<String, Object> map, String prefix, Set<String> allowed) {
        for (String key : map.keySet()) {
            if (!allowed.contains(key)) {
                throw invalid("unknown key " + prefix + key + " (known: " + new java.util.TreeSet<>(allowed) + ")");
            }
        }
    }

    /**
     * The system of a {@code connector: real} target: an instance of its class, made when the resource is loaded (the
     * class is the test's, which a build reading the manifest earlier does not have), or none restored.
     */
    private static java.util.function.Supplier<com.github.wadahiro.midpoint.tester.RealSystem> realSystem(
            Map<String, Object> spec, String where) {
        Object system = spec.get("system");
        Object restore = spec.get("restore");
        if (restore != null && !"none".equals(restore.toString())) {
            throw invalid(where + ".restore: none, not " + restore);
        }
        if (system == null) {
            if (restore == null) {
                throw invalid(where + ": a real system the tester restores (system: <class implementing RealSystem>),"
                        + " or restore: none");
            }
            return () -> ResourceOptions.NO_RESTORE;
        }
        if (restore != null) {
            throw invalid(where + ": system or restore: none, not both");
        }
        return () -> {
            try {
                ClassLoader loader = Thread.currentThread().getContextClassLoader();
                Class<?> type = Class.forName(system.toString(), true,
                        loader != null ? loader : Manifest.class.getClassLoader());
                return (com.github.wadahiro.midpoint.tester.RealSystem) type.getConstructor().newInstance();
            } catch (ReflectiveOperationException | ClassCastException | LinkageError e) {
                throw invalid(where + ".system: " + system + " is no RealSystem with a public constructor without"
                        + " arguments: " + e);
            }
        };
    }

    private static Map<String, String> stringMap(Object value, String where) {
        Map<String, String> out = new LinkedHashMap<>();
        map(value, where).forEach((k, v) -> out.put(k, String.valueOf(v)));
        return out;
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
