package io.github.benjsicam.blog.gateway.web;

import io.github.benjsicam.blog.gateway.config.GatewayProperties;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy;
import org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter.CrossOriginResourcePolicy;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * The HTTP side of the gateway: the filters in front of every request, the security headers, and the WebSocket limits.
 * Users sign in with cookies that the GraphQL resolvers read (see the auth package): Spring Security only adds the
 * security headers here, as no URL needs a login.
 */
@Configuration(proxyBeanMethods = false)
public class WebConfiguration {

    /** The path of the GraphQL endpoint, over HTTP and WebSocket alike. */
    public static final String GRAPHQL_PATH = "/";

    /** The largest request body, and WebSocket message, that the gateway takes. */
    public static final int BODY_LIMIT = 1024 * 1024;

    @Bean
    ClientAddresses clientAddresses(GatewayProperties properties) {
        return new ClientAddresses(properties.trustProxy());
    }

    @Bean
    FilterRegistrationBean<RequestIdFilter> requestIdFilter(ClientAddresses clientAddresses) {
        return registration(new RequestIdFilter(clientAddresses), Ordered.HIGHEST_PRECEDENCE);
    }

    @Bean
    FilterRegistrationBean<BodyLimitFilter> bodyLimitFilter() {
        return registration(new BodyLimitFilter(BODY_LIMIT), Ordered.HIGHEST_PRECEDENCE + 1);
    }

    @Bean
    FilterRegistrationBean<WebSocketOriginFilter> webSocketOriginFilter(GatewayProperties properties) {
        return registration(new WebSocketOriginFilter(properties.corsOrigins()), Ordered.HIGHEST_PRECEDENCE + 2);
    }

    @Bean
    FilterRegistrationBean<CorsFilter> corsFilter(GatewayProperties properties) {
        return registration(new CorsFilter(GRAPHQL_PATH, properties.corsOrigins()), Ordered.HIGHEST_PRECEDENCE + 3);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                // The API takes JSON only, which a cross-site page cannot send without passing CORS (see CorsFilter)
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Spring Security's defaults (nosniff, frame denial, HSTS over HTTPS, no caching), and a few more. The
                // only page, GraphiQL, loads its scripts from a CDN and inline, so there is no Content-Security-Policy.
                .headers(headers -> headers
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .crossOriginOpenerPolicy(opener -> opener.policy(CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .crossOriginResourcePolicy(resource -> resource.policy(CrossOriginResourcePolicy.SAME_ORIGIN)));
        return http.build();
    }

    /** The largest WebSocket message: as large as a request body. */
    @Bean
    ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(BODY_LIMIT);
        container.setMaxBinaryMessageBufferSize(BODY_LIMIT);
        return container;
    }

    private static <F extends jakarta.servlet.Filter> FilterRegistrationBean<F> registration(F filter, int order) {
        FilterRegistrationBean<F> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(order);
        return registration;
    }
}
