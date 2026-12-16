package com.github.wadahiro.midpoint.tester.internal;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.wadahiro.midpoint.tester.HttpRequest;
import com.sun.net.httpserver.HttpServer;

/**
 * The stand-in for the HTTP services of the manifest's {@code http.redirect}: the deployment's copy names them by a
 * host of the tester's own ({@link #HOST}, e.g. {@code https://hooks.example.com/x} becomes
 * {@code http://tester-http.invalid/hooks.example.com/x}), and the JVM's proxy selector sends that host to an
 * in-memory HTTP server, which records the request and answers {@code 200}. The server's port is the JVM's, never in
 * the database (a cached deployment restored in another JVM works as is); HTTPS needs no certificate (the copy says
 * {@code http}). Clients that ask the default {@link ProxySelector} get it: {@code java.net.URL}'s connections, so a
 * Groovy script's {@code new URL(url).openConnection()}; a client that does not (Apache HttpClient by default, the
 * JDK's HttpClient without a proxy) reaches the redirected URL's host, which does not resolve. Such a client is given
 * the server's own address instead: the system property {@value #URL_PROPERTY} ({@code http://127.0.0.1:<port>}, set
 * before midPoint starts), e.g. {@code issuer.base-url=${tester.http.url}/issuer} in the properties of the
 * deployment's beans. A test sets the answers ({@link #respond}); without one a request gets {@code 200} and no body.
 */
public final class HttpStandIn {

    /** The tester's host of the redirected URLs (the {@code .invalid} TLD resolves nowhere). */
    public static final String HOST = "tester-http.invalid";

    /** The system property with the server's own address ({@code http://127.0.0.1:<port>}). */
    public static final String URL_PROPERTY = "tester.http.url";

    private static HttpStandIn instance;

    /** One response: the status, the body (null: none) and the headers to send with them. */
    public static final class Reply {
        final int status;
        final String body;
        final Map<String, String> headers;

        public Reply(int status, String body, Map<String, String> headers) {
            this.status = status;
            this.body = body;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        }
    }

    /** What a sequence answers once every reply of it was given. */
    public enum AfterLast {
        /** The last reply again, for every further request. */
        REPEAT,
        /** {@value #EXHAUSTED_STATUS} with a body that says the sequence is used up, so the test notices an extra request. */
        FAIL;

        static final int EXHAUSTED_STATUS = 500;
    }

    /** An answer of the test: to the requests of the method whose URL or path starts with the prefix. */
    private static final class Answer {
        final String method;
        final String prefix;
        final List<Reply> replies;
        final AfterLast after;
        /** The requests answered so far; a sequence moves on by it. */
        final AtomicInteger served = new AtomicInteger();

        Answer(String method, String prefix, List<Reply> replies, AfterLast after) {
            this.method = method;
            this.prefix = prefix;
            this.replies = replies;
            this.after = after;
        }

        boolean matches(String method, String url, String path) {
            return this.method.equalsIgnoreCase(method)
                    && (prefix.contains("://") ? url.startsWith(prefix) : path.startsWith(prefix));
        }

        Reply next() {
            int index = served.getAndUpdate(n -> Math.min(n + 1, replies.size()));
            if (index < replies.size()) {
                return replies.get(index);
            }
            return after == AfterLast.REPEAT ? replies.get(replies.size() - 1)
                    : new Reply(AfterLast.EXHAUSTED_STATUS,
                            "The tester's HTTP stand-in answered all " + replies.size() + " replies of the sequence for "
                                    + method + " " + prefix, Map.of());
        }
    }

    private final List<Answer> answers = new CopyOnWriteArrayList<>();

    private final HttpServer server;
    private final List<HttpRequest> requests = new CopyOnWriteArrayList<>();
    /** The redirected URL prefixes as written, by their redirected form; for the original URL of a request. */
    private final Map<String, String> originals = new LinkedHashMap<>();

    private HttpStandIn() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String body;
            try (InputStream in = exchange.getRequestBody()) {
                body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            String url = original(exchange.getRequestURI());
            requests.add(new HttpRequest(exchange.getRequestMethod(), url, exchange.getRequestHeaders(), body));
            Answer answer = answer(exchange.getRequestMethod(), url);
            Reply reply = answer == null ? new Reply(200, null, Map.of()) : answer.next();
            reply.headers.forEach((name, value) -> exchange.getResponseHeaders().set(name, value));
            if (reply.body == null) {
                exchange.sendResponseHeaders(reply.status, -1);
            } else {
                byte[] bytes = reply.body.getBytes(StandardCharsets.UTF_8);
                String trimmed = reply.body.trim();
                if (!exchange.getResponseHeaders().containsKey("Content-Type")) {
                    exchange.getResponseHeaders().set("Content-Type", trimmed.startsWith("{") || trimmed.startsWith("[")
                            ? "application/json; charset=UTF-8" : "text/plain; charset=UTF-8");
                }
                exchange.sendResponseHeaders(reply.status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        InetSocketAddress address = server.getAddress();
        System.setProperty(URL_PROPERTY, "http://" + address.getAddress().getHostAddress() + ":" + address.getPort());
        ProxySelector previous = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                if (uri != null && HOST.equalsIgnoreCase(uri.getHost())) {
                    return List.of(new Proxy(Proxy.Type.HTTP, address));
                }
                return previous != null ? previous.select(uri) : List.of(Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress socket, IOException e) {
                if (previous != null) {
                    previous.connectFailed(uri, socket, e);
                }
            }
        });
    }

    /** The JVM's stand-in, started (and the proxy selector installed) on first use. */
    public static synchronized HttpStandIn get() {
        if (instance == null) {
            try {
                instance = new HttpStandIn();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException("Cannot start the tester's HTTP stand-in", e);
            }
        }
        return instance;
    }

    /** The text with each URL prefix (e.g. {@code https://hooks.example.com}) moved to {@link #HOST}. */
    public synchronized String redirect(String text, List<String> prefixes) {
        for (String prefix : prefixes) {
            String redirected = redirected(prefix);
            originals.put(redirected, prefix);
            text = text.replace(prefix, redirected);
        }
        return text;
    }

    /** The requests received since {@link #clear()}, in the order received. */
    public List<HttpRequest> requests() {
        return new ArrayList<>(requests);
    }

    public void clear() {
        requests.clear();
        answers.clear();
    }

    /** The requests received and the answers given so far, to go back to ({@link #restore}): a checkpoint of the test. */
    static synchronized Object[] captureIfStarted() {
        return instance == null ? null
                : new Object[] { instance.requests.size(), new ArrayList<>(instance.answers), servedCounts(instance.answers) };
    }

    /** Back to what {@link #captureIfStarted} took: the later requests forgotten, the answers as then. */
    @SuppressWarnings("unchecked")
    static synchronized void restore(Object[] captured) {
        if (instance == null || captured == null) {
            return;
        }
        int requests = (Integer) captured[0];
        while (instance.requests.size() > requests) {
            instance.requests.remove(instance.requests.size() - 1);
        }
        List<Answer> answers = (List<Answer>) captured[1];
        int[] served = (int[]) captured[2];
        for (int i = 0; i < answers.size(); i++) {
            answers.get(i).served.set(served[i]);
        }
        instance.answers.clear();
        instance.answers.addAll(answers);
    }

    private static int[] servedCounts(List<Answer> answers) {
        return answers.stream().mapToInt(a -> a.served.get()).toArray();
    }

    /**
     * Answers the requests of the method whose URL (a prefix with a scheme, as the configuration has it) or path (a
     * prefix starting with {@code /}) matches: the status and the body ({@code application/json} when it is an object
     * or an array, else text; null: none), until {@link #clear()}. The last answer given for a request wins.
     */
    public void respond(String method, String prefix, int status, String body) {
        respond(method, prefix, status, body, Map.of());
    }

    /** As {@link #respond(String, String, int, String)}, with response headers (a {@code Content-Type} given here wins). */
    public void respond(String method, String prefix, int status, String body, Map<String, String> headers) {
        respondSequence(method, prefix, AfterLast.REPEAT, List.of(new Reply(status, body, headers)));
    }

    /**
     * Answers the requests that match, the first with the first reply, the second with the second..., then as
     * {@code after} says. The count starts when the answer is given, and a later answer for the same requests wins as
     * with {@link #respond}.
     */
    public void respondSequence(String method, String prefix, AfterLast after, List<Reply> replies) {
        if (replies.isEmpty()) {
            throw new IllegalArgumentException("A sequence of answers needs at least one reply");
        }
        Writes.count();
        answers.add(0, new Answer(method, prefix, List.copyOf(replies), after));
    }

    /** How many requests of the method whose URL or path starts with the prefix arrived since {@link #clear()}. */
    public long count(String method, String prefix) {
        Answer matcher = new Answer(method, prefix, List.of(), AfterLast.REPEAT);
        return requests.stream().filter(r -> matcher.matches(r.method(), r.url(), pathOf(r.url()))).count();
    }

    private Answer answer(String method, String url) {
        String path = pathOf(url);
        for (Answer a : answers) {
            if (a.matches(method, url, path)) {
                return a;
            }
        }
        return null;
    }

    private static String pathOf(String url) {
        try {
            String path = URI.create(url).getRawPath();
            return path == null ? "" : path;
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    /** Clears the requests and answers of the stand-in, if it was started (the runtime starts it before midPoint). */
    static synchronized void clearIfStarted() {
        if (instance != null) {
            instance.clear();
        }
    }

    static String redirected(String prefix) {
        return "http://" + HOST + "/" + prefix.replaceFirst("^[A-Za-z][A-Za-z0-9+.-]*://", "");
    }

    /**
     * The request's URL as the configuration has it: the longest redirected prefix it starts with, given back; a
     * request made to the server's own address keeps it.
     */
    private synchronized String original(URI uri) {
        if (!uri.isAbsolute()) {
            // not through the proxy selector: a client given the server's own address
            return System.getProperty(URL_PROPERTY) + uri;
        }
        String url = uri.toString();
        String best = null;
        for (String redirected : originals.keySet()) {
            if (url.startsWith(redirected) && (best == null || redirected.length() > best.length())) {
                best = redirected;
            }
        }
        return best != null ? originals.get(best) + url.substring(best.length()) : url;
    }
}
