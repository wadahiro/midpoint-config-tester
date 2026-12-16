package com.github.wadahiro.midpoint.configtester;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.wadahiro.midpoint.tester.internal.HttpStandIn;

/**
 * The tester's HTTP stand-in ({@link MidPointConfigTester#httpServer()}): the services the manifest's {@code http.redirect} moves
 * there, and any client given its address ({@code ${tester.http.url}}, e.g. the base URL in the properties of a
 * deployment's beans). A test sets what it answers; the requests are in {@link MidPointConfigTester#httpRequests()}. The answers
 * are forgotten after the test.
 *
 * <pre>{@code
 * t.httpServer().on("POST", "/issuer/api/issue").respond(200, "{\"serial\": \"01\"}");
 * t.httpServer().on("POST", "https://hooks.example.com/notify").respond(503, null);
 * t.httpServer().on("GET", "/items/1").respond(201, "{}", Map.of("Location", "/items/1"));
 * // a client that retries: the first request fails, the second succeeds
 * t.httpServer().on("POST", "/items/search").respondSequence(
 *         HttpServer.reply(429, null, Map.of("Retry-After", "120")),
 *         HttpServer.reply(200, "{\"items\": []}"));
 * }</pre>
 */
public final class HttpServer {

    HttpServer() {
    }

    /**
     * The requests of the method (GET, POST...) whose URL starts with the prefix (with a scheme: as the configuration
     * has it) or whose path does (starting with {@code /}).
     */
    public Requests on(String method, String prefix) {
        return new Requests(method, prefix);
    }

    /** A response for {@link Requests#respondSequence}: the status and the body (null: none). */
    public static Reply reply(int status, String body) {
        return new Reply(status, body, Map.of());
    }

    /** A response with headers (e.g. {@code Retry-After}, {@code Location}). */
    public static Reply reply(int status, String body, Map<String, String> headers) {
        return new Reply(status, body, headers);
    }

    /** The address of the stand-in for clients that do not use the JVM's proxy selector. */
    public String url() {
        return System.getProperty(HttpStandIn.URL_PROPERTY);
    }

    /** One response of a sequence ({@link HttpServer#reply}). */
    public static final class Reply {
        final HttpStandIn.Reply reply;

        Reply(int status, String body, Map<String, String> headers) {
            this.reply = new HttpStandIn.Reply(status, body, headers);
        }
    }

    public static final class Requests {
        private final String method;
        private final String prefix;

        Requests(String method, String prefix) {
            this.method = method;
            this.prefix = prefix;
        }

        /** Answers them with the status and the body (JSON when an object or an array; null: no body). */
        public HttpServer respond(int status, String body) {
            HttpStandIn.get().respond(method, prefix, status, body);
            return new HttpServer();
        }

        /** As {@link #respond(int, String)}, with response headers (a {@code Content-Type} given here wins). */
        public HttpServer respond(int status, String body, Map<String, String> headers) {
            HttpStandIn.get().respond(method, prefix, status, body, headers);
            return new HttpServer();
        }

        /**
         * Answers the first request with the first reply, the second with the second..., and every request after the
         * last reply with the last one again. The count starts now, and ends with the test.
         */
        public HttpServer respondSequence(Reply... replies) {
            return respondSequence(HttpStandIn.AfterLast.REPEAT, replies);
        }

        /**
         * As {@link #respondSequence(Reply...)}, but a request after the last reply gets {@code 500}: a client
         * that retries more often than the test expects is seen as a failure.
         */
        public HttpServer respondSequenceThenFail(Reply... replies) {
            return respondSequence(HttpStandIn.AfterLast.FAIL, replies);
        }

        /** How many requests of this method and URL arrived since the test began. */
        public long count() {
            return HttpStandIn.get().count(method, prefix);
        }

        private HttpServer respondSequence(HttpStandIn.AfterLast after, Reply[] replies) {
            HttpStandIn.get().respondSequence(method, prefix, after,
                    Arrays.stream(replies).map(r -> r.reply).collect(Collectors.toList()));
            return new HttpServer();
        }
    }
}
