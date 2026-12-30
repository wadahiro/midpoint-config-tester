package com.github.wadahiro.midpoint.tester.internal;

import java.net.URI;
import com.evolveum.midpoint.authentication.api.AuthModule;
import com.evolveum.midpoint.authentication.api.config.MidpointAuthentication;
import com.evolveum.midpoint.authentication.api.config.ModuleAuthentication;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.Filter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.filter.RequestContextFilter;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.evolveum.midpoint.rest.impl.MidpointAbstractHttpMessageConverter;
import com.evolveum.midpoint.rest.impl.RestConfig;

/**
 * midPoint's REST API in the tester's JVM (4.8+), without an HTTP server: Spring's MockMvc over a web context whose
 * parent is the tester's context. The web context has midPoint's REST controllers and message converters
 * ({@code RestConfig}) and its authentication ({@code com.evolveum.midpoint.authentication}: {@code SecurityConfigurer}
 * builds the security filter chain, whose {@code MidpointAuthFilter} authenticates a request by the security policy's
 * sequence of the REST channel). It starts on the first request of the JVM and stays: it holds no state of a test (the
 * policy, the users and their authorizations are read per request from the repository). Each request has a session
 * of its own (REST is session-less); the thread's security context, which the filter chain sets and clears, is put
 * back after it.
 */
final class RestImpl {

    private static MockMvc mvc;

    private final MidPointImpl mp;

    RestImpl(MidPointImpl mp) {
        this.mp = mp;
    }

    /** midPoint's REST layer, as its web application configures it. */
    @Configuration
    @EnableWebMvc
    @Import(RestConfig.class)
    static class WebConfig implements WebMvcConfigurer {

        @Autowired
        List<MidpointAbstractHttpMessageConverter<?>> midpointConverters;

        // a bean: it runs after the scans of the configuration classes (RestConfig's), which register the controllers
        @org.springframework.context.annotation.Bean
        static LeaveOut leaveOut() {
            return new LeaveOut();
        }

        // Spring Boot puts the converter beans first (HttpMessageConverters); plain @EnableWebMvc appends its own
        // first, whose JSON converter does not know midPoint's objects
        @Override
        public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
            converters.addAll(0, midpointConverters);
        }
    }

    /**
     * The controllers of midPoint's smart integration (4.11: AI-assisted connector development and schema mapping),
     * left out of the web context: their services are in modules the tester does not have.
     */
    private static final java.util.Set<String> LEFT_OUT = java.util.Set.of("connectorDevelopmentRestController",
            "smartIntegrationRestController");

    /** Leaves {@link #LEFT_OUT} out of the bean definitions the scans found. */
    static class LeaveOut implements org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor {

        @Override
        public void postProcessBeanDefinitionRegistry(
                org.springframework.beans.factory.support.BeanDefinitionRegistry registry) {
            for (String name : LEFT_OUT) {
                if (registry.containsBeanDefinition(name)) {
                    registry.removeBeanDefinition(name);
                }
            }
        }

        @Override
        public void postProcessBeanFactory(
                org.springframework.beans.factory.config.ConfigurableListableBeanFactory factory) {
        }
    }

    /** Whether the line has REST calls in the tester: it has. */
    void available() {
    }

    /** A browser without a login opens a mailed link. */
    BrowserLogin followLink(String link) {
        // the scheme, the host and the context path are the web server's, not the filter chain's
        int auth = link.indexOf("/auth/");
        if (auth < 0) {
            throw new AssertionError("Not a link of midPoint's authentication (no /auth/ in it): " + link
                    + ". A sequence of the reset password channel is at /auth/<urlSuffix>; 4.8's"
                    + " midpoint.createPasswordResetLink writes /confirm/reset, which a notifier rewrites");
        }
        // a URI: the link is encoded already, a String would be encoded again
        URI uri = URI.create(link.substring(auth));
        return browse(session -> send(MockMvcRequestBuilders.request(HttpMethod.GET, uri)
                .servletPath(uri.getPath()), session).getResponse());
    }

    /** A browser opens the sequence's login page and posts its login form. */
    BrowserLogin signIn(String user, String password, String urlSuffix) {
        String base = "/auth/" + urlSuffix;
        return browse(session -> {
            MvcResult page = send(MockMvcRequestBuilders.request(HttpMethod.GET, URI.create(base + "/login"))
                    .servletPath(base + "/login"), session);
            String target = formModule(session, urlSuffix) + "/spring_security_login";
            MockHttpServletRequestBuilder post = MockMvcRequestBuilders
                    .request(HttpMethod.POST, URI.create(target))
                    .servletPath(target)
                    .param("username", user)
                    .param("password", password);
            CsrfToken csrf = (CsrfToken) page.getRequest().getAttribute(CsrfToken.class.getName());
            if (csrf != null) {
                post.param(csrf.getParameterName(), csrf.getToken());
            }
            return send(post, session).getResponse();
        });
    }

    /** The path of the sequence's login form module, which the authentication the login page started knows. */
    private static String formModule(MockHttpSession session, String urlSuffix) {
        Object stored = session.getAttribute("SPRING_SECURITY_CONTEXT");
        Object started = stored instanceof SecurityContext ? ((SecurityContext) stored).getAuthentication() : null;
        List<String> modules = new ArrayList<>();
        if (started instanceof MidpointAuthentication) {
            // midPoint starts the GUI's default sequence for a suffix no sequence has: a mistyped one would pass
            String actual = ((MidpointAuthentication) started).getSequence().getChannel().getUrlSuffix();
            if (!"default".equals(urlSuffix) && !urlSuffix.equals(actual)) {
                throw new AssertionError("No authentication sequence has urlSuffix '" + urlSuffix + "' (midPoint"
                        + " would sign in at the default one, of urlSuffix '" + actual + "')");
            }
            for (AuthModule<?> module : ((MidpointAuthentication) started).getAuthModules()) {
                ModuleAuthentication authentication = module.getBaseModuleAuthentication();
                String type = authentication.getModuleTypeName();
                if ("LoginForm".equalsIgnoreCase(type) || "Ldap".equalsIgnoreCase(type)) {
                    return authentication.getPrefix().replaceAll("/+$", "");
                }
                modules.add(type);
            }
        }
        String suffix = started instanceof MidpointAuthentication
                ? ((MidpointAuthentication) started).getSequence().getChannel().getUrlSuffix() : urlSuffix;
        throw new AssertionError("The authentication sequence of urlSuffix '" + suffix + "' has no login form to"
                + " sign in at (its modules: " + modules + ")");
    }

    /** The requests of one browser, its authentication read from its session. */
    private interface Browsing {
        MockHttpServletResponse run(MockHttpSession session) throws Exception;
    }

    private MvcResult send(MockHttpServletRequestBuilder request, MockHttpSession session) throws Exception {
        SecurityContextHolder.clearContext();
        return mvc().perform(request.session(session)).andReturn();
    }

    /** The status the chain answers the page with: 404 once it lets the request through (no Wicket behind it). */
    private int status(String redirect, MockHttpSession session) {
        SecurityContext context = SecurityContextHolder.getContext();
        org.springframework.security.core.Authentication before = context.getAuthentication();
        try {
            URI uri = URI.create(redirect);
            return send(MockMvcRequestBuilders.request(HttpMethod.GET, uri).servletPath(uri.getPath()), session)
                    .getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException("midPoint failed answering " + redirect, e);
        } finally {
            SecurityContextHolder.setContext(context);
            context.setAuthentication(before);
        }
    }

    private BrowserLogin browse(Browsing browsing) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext context = SecurityContextHolder.getContext();
        org.springframework.security.core.Authentication before = context.getAuthentication();
        MockHttpServletResponse response;
        try {
            response = browsing.run(session);
        } catch (Exception e) {
            throw new IllegalStateException("midPoint failed answering the login", e);
        } finally {
            SecurityContextHolder.setContext(context);
            context.setAuthentication(before);
        }
        Object stored = session.getAttribute("SPRING_SECURITY_CONTEXT");
        org.springframework.security.core.Authentication authentication =
                stored instanceof SecurityContext ? ((SecurityContext) stored).getAuthentication() : null;
        if (authentication != null && authentication.isAuthenticated()) {
            String redirect = response.getRedirectedUrl();
            return new BrowserLogin(authentication, redirect, null, redirect == null ? 0 : status(redirect, session));
        }
        Object failure = session.getAttribute("SPRING_SECURITY_LAST_EXCEPTION");
        BrowserLogin refused = new BrowserLogin(null, response.getRedirectedUrl(), failure instanceof Exception
                ? ((Exception) failure).getMessage()
                : "status " + response.getStatus() + ", redirect " + response.getRedirectedUrl(), 0);
        refused.failureType = failure != null ? failure.getClass().getSimpleName() : null;
        return refused;
    }

    RestExchange perform(String method, String path, Map<String, List<String>> headers, String contentType,
            byte[] body) throws Exception {
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("A REST path starts with /: " + path);
        }
        String pathOnly = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
                // the whole path: midPoint's filter chain matches its channels on the servlet path, and takes an
                // empty one as a public URL
                .servletPath(pathOnly)
                .session(new MockHttpSession());
        headers.forEach((name, values) -> values.forEach(value -> request.header(name, value)));
        if (body != null) {
            request.content(body);
            request.contentType(contentType);
        }
        SecurityContext context = SecurityContextHolder.getContext();
        org.springframework.security.core.Authentication authentication = context.getAuthentication();
        MockHttpServletResponse response;
        try {
            response = mvc().perform(request).andReturn().getResponse();
        } finally {
            SecurityContextHolder.setContext(context);
            context.setAuthentication(authentication);
        }
        if (response.getStatus() == 500 && !hasGlobalSecurityPolicy()) {
            throw new IllegalStateException("midPoint answered " + method + " " + path + " with 500: its system"
                    + " configuration has no globalSecurityPolicyRef, so the REST channel has no authentication."
                    + " midPoint's initial system configuration references its default security policy"
                    + " (00000000-0000-0000-0000-000000000120); a deployment that replaces the system configuration"
                    + " keeps the reference, or names a security policy of its own");
        }
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String name : response.getHeaderNames()) {
            out.put(name, new ArrayList<>(response.getHeaders(name)));
        }
        return new RestExchange(response.getStatus(), out, response.getContentAsByteArray());
    }

    private boolean hasGlobalSecurityPolicy() {
        try {
            return mp.bean(com.evolveum.midpoint.repo.api.RepositoryService.class).getObject(
                    com.evolveum.midpoint.xml.ns._public.common.common_3.SystemConfigurationType.class,
                    com.evolveum.midpoint.xml.ns._public.common.common_3.SystemObjectsType.SYSTEM_CONFIGURATION.value(), null,
                    new com.evolveum.midpoint.schema.result.OperationResult("REST security policy"))
                    .asObjectable().getGlobalSecurityPolicyRef() != null;
        } catch (Exception e) {
            return true;
        }
    }

    private synchronized MockMvc mvc() {
        if (mvc == null) {
            long t = Timing.start();
            AnnotationConfigWebApplicationContext web = new AnnotationConfigWebApplicationContext();
            web.setParent(mp.bean(ApplicationContext.class));
            web.setServletContext(new MockServletContext());
            web.register(WebConfig.class);
            web.scan("com.evolveum.midpoint.authentication");
            web.refresh();
            // the pages' authorizations, which the application loads at its start: without them the filter chain denies
            // every page
            web.getBean(com.evolveum.midpoint.authentication.impl.authorization.DescriptorLoaderImpl.class).loadData();
            // RequestContextFilter first: the session and request scoped beans of the security configuration need a
            // current request
            mvc = MockMvcBuilders.webAppContextSetup(web)
                    .addFilters(new RequestContextFilter(), web.getBean("springSecurityFilterChain", Filter.class))
                    .build();
            Timing.end("rest.webContext", t);
        }
        return mvc;
    }
}
