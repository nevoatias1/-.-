package com.eventshare.config;

import com.eventshare.controller.ApiErrors.ErrorBody;
import com.eventshare.model.User;
import com.eventshare.repository.UserRepository;
import com.eventshare.security.CurrentUser;
import com.eventshare.security.JwtService;
import com.eventshare.service.GuestService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

@Configuration
public class SecurityConfig {
    private static final RequestMatcher PUBLIC_ROUTES = new OrRequestMatcher(
            new AntPathRequestMatcher("/api/health", "GET"),
            new AntPathRequestMatcher("/api/auth/login", "POST"),
            new AntPathRequestMatcher("/api/public/**"));
    private static final RequestMatcher SPA_READS = new AndRequestMatcher(
            new NegatedRequestMatcher(new AntPathRequestMatcher("/api/**")),
            new OrRequestMatcher(new AntPathRequestMatcher("/**", "GET"),
                    new AntPathRequestMatcher("/**", "HEAD")));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwt, UserRepository users,
                                            ObjectMapper mapper, @Qualifier("apiCors") CorsConfigurationSource apiCors,
                                            Environment environment)
            throws Exception {
        var bearerTokens = new DefaultBearerTokenResolver();
        boolean prod = environment.matchesProfiles("prod");
        if (prod) {
            http.headers(headers -> headers
                    .contentSecurityPolicy(policy -> policy.policyDirectives("frame-ancestors 'none'"))
                    .referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER)));
        }
        return http
                .addFilter(corsFilter(apiCors, mapper))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                            .requestMatchers(PUBLIC_ROUTES).permitAll();
                    if (prod) auth.requestMatchers(SPA_READS).permitAll();
                    auth.requestMatchers("/api/admin/**").hasRole("SUPER_ADMIN")
                            .anyRequest().authenticated();
                })
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> unauthorized(response, mapper))
                        .accessDeniedHandler((request, response, error) ->
                                writeError(response, mapper, 403, "access denied")))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint((request, response, error) -> unauthorized(response, mapper))
                        .bearerTokenResolver(request -> PUBLIC_ROUTES.matches(request) || (prod && SPA_READS.matches(request))
                                ? null : bearerTokens.resolve(request))
                        .jwt(config -> config.decoder(jwt.decoder()).jwtAuthenticationConverter(token -> {
                            UUID id;
                            try {
                                id = UUID.fromString(token.getSubject());
                            } catch (IllegalArgumentException | NullPointerException ex) {
                                throw new InvalidBearerTokenException("Invalid token subject");
                            }
                            User user = users.findById(id).filter(User::isEnabled)
                                    .filter(account -> Long.toString(account.getTokenVersion())
                                            .equals(token.getClaims().get(JwtService.TOKEN_VERSION)))
                                    .orElseThrow(() -> new InvalidBearerTokenException("User unavailable"));
                            return UsernamePasswordAuthenticationToken.authenticated(CurrentUser.from(user), null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                        })))
                .build();
    }

    @Bean
    CorsConfigurationSource apiCors(@Value("${app.client-origin}") String clientOrigin) {
        if (clientOrigin.isBlank() || clientOrigin.contains("*")) {
            throw new IllegalStateException("CLIENT_ORIGIN must specify a single client origin");
        }
        var config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(clientOrigin));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", GuestService.TOKEN_HEADER));
        config.setExposedHeaders(List.of(HttpHeaders.CONTENT_DISPOSITION));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    private static CorsFilter corsFilter(CorsConfigurationSource source, ObjectMapper mapper) {
        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new DefaultCorsProcessor() {
            @Override
            protected void rejectRequest(ServerHttpResponse response) throws IOException {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                mapper.writeValue(response.getBody(), new ErrorBody("access denied"));
            }
        });
        return filter;
    }

    private static void unauthorized(HttpServletResponse response, ObjectMapper mapper) throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        writeError(response, mapper, 401, "authentication required");
    }

    private static void writeError(HttpServletResponse response, ObjectMapper mapper, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), new ErrorBody(message));
    }
}
