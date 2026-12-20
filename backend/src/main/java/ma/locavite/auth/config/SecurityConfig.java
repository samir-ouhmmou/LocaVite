package ma.locavite.auth.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ma.locavite.auth.repository.UserRepository;
import ma.locavite.common.security.CsrfOriginCheckFilter;
import ma.locavite.common.security.SensitiveEndpointRateLimitFilter;
import ma.locavite.payment.cmi.filter.CmiWebhookFilter;
import ma.locavite.payment.cmi.filter.IdempotencyFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final Set<String> CSRF_SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final String XSRF_COOKIE_NAME = "XSRF-TOKEN";
    private static final String XSRF_HEADER_NAME = "X-XSRF-TOKEN";

    private final UserRepository userRepository;
    private final SecurityHardeningProperties hardeningProperties;

    public SecurityConfig(UserRepository userRepository,
                          SecurityHardeningProperties hardeningProperties) {
        this.userRepository = userRepository;
        this.hardeningProperties = hardeningProperties;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public UserDetailsService userDetailsService() {
        return username -> userRepository.findByEmail(username)
                .orElseThrow(() -> new UsernameNotFoundException("Identifiants invalides"));
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService());
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            CmiWebhookFilter cmiWebhookFilter,
            IdempotencyFilter idempotencyFilter,
            SensitiveEndpointRateLimitFilter sensitiveEndpointRateLimitFilter,
            CsrfOriginCheckFilter csrfOriginCheckFilter) throws Exception {

        CookieCsrfTokenRepository csrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfTokenRepository.setCookieCustomizer(cookie -> cookie
                .sameSite("Strict")
                .secure(hardeningProperties.isRequireHttps())
                .path("/"));

        CsrfTokenRequestAttributeHandler csrfRequestHandler = new CsrfTokenRequestAttributeHandler();
        csrfRequestHandler.setCsrfRequestAttributeName(null);

        http
            .csrf(csrf -> {
                if (!hardeningProperties.getCsrf().isEnabled()) {
                    csrf.disable();
                    return;
                }
                csrf.csrfTokenRepository(csrfTokenRepository)
                    .csrfTokenRequestHandler(csrfRequestHandler)
                    .requireCsrfProtectionMatcher(buildCsrfRequestMatcher());
            })
            .cors(Customizer.withDefaults())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authenticationProvider(authenticationProvider())
            .headers(headers -> {
                headers.contentTypeOptions(Customizer.withDefaults());
                headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::deny);
                headers.referrerPolicy(referrer -> referrer
                        .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN));
                headers.contentSecurityPolicy(csp -> csp
                        .policyDirectives(hardeningProperties.getHeaders().getContentSecurityPolicy()));
                headers.permissionsPolicy(permissions -> permissions
                        .policy(hardeningProperties.getHeaders().getPermissionsPolicy()));
                headers.httpStrictTransportSecurity(hsts -> hsts
                        .includeSubDomains(true)
                        .maxAgeInSeconds(31536000)
                        .preload(true));
            })
            .requiresChannel(channel -> {
                if (hardeningProperties.isRequireHttps()) {
                    channel.requestMatchers("/api/payments/**").requiresSecure();
                    channel.requestMatchers("/api/public/invoices/**").requiresSecure();
                    channel.requestMatchers("/api/notifications/twilio/whatsapp/**").requiresSecure();
                    channel.requestMatchers("/api/iot/**").requiresSecure();
                }
            })
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers("/api/auth/**").permitAll()
                    .requestMatchers("/api/payments/cmi/callback", "/api/payments/cmi/webhook").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/reservations/quote").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/reservations/*/contract/digital").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/brands", "/api/categories").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/seasons", "/api/seasons/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/sale-listings", "/api/sale-listings/**").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/sale-listings/*/contact").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/vehicles", "/api/vehicles/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/vehicles/*/photos/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/recommendations/similar/**").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/vehicles", "/api/vehicles/**")
                        .hasAnyRole("AGENCE", "ADMIN")
                    .requestMatchers(HttpMethod.PUT, "/api/vehicles/**")
                        .hasAnyRole("AGENCE", "ADMIN")
                    .requestMatchers(HttpMethod.DELETE, "/api/vehicles/**")
                        .hasAnyRole("AGENCE", "ADMIN")
                    .requestMatchers(HttpMethod.GET, "/api/chatbot/stats")
                        .hasRole("ADMIN")
                    .requestMatchers("/api/chatbot", "/api/chatbot/**", "/api/push", "/api/push/**")
                        .permitAll()
                    .requestMatchers("/actuator/health", "/actuator/health/**").permitAll();

                if (hardeningProperties.isSwaggerPublic()) {
                    auth.requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").permitAll();
                } else {
                    auth.requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").hasRole("ADMIN");
                }

                if (hardeningProperties.isActuatorRequireAdmin()) {
                    auth.requestMatchers("/actuator/**").hasRole("ADMIN");
                } else {
                    auth.requestMatchers("/actuator/**").permitAll();
                }

                auth.anyRequest().authenticated();
            })
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"timestamp\":\"" + LocalDateTime.now() + "\",\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Authentification requise\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"timestamp\":\"" + LocalDateTime.now() + "\",\"status\":403,\"error\":\"Forbidden\",\"message\":\"Accès refusé\"}");
                })
            )
            .addFilterBefore(sensitiveEndpointRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(csrfOriginCheckFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(cmiWebhookFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(idempotencyFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * Applique la validation double-submit CSRF sur les requêtes d'écriture lorsque
     * strictDoubleSubmit est activé ou lorsqu'un cookie/en-tête CSRF est présent
     * (en excluant les callbacks signés HMAC de CMI).
     */
    private RequestMatcher buildCsrfRequestMatcher() {
        return request -> {
            String method = request.getMethod();
            if (method == null || CSRF_SAFE_METHODS.contains(method.toUpperCase())) {
                return false;
            }
            String uri = request.getRequestURI();
            if (uri != null && (uri.endsWith("/api/payments/cmi/webhook") || uri.endsWith("/api/payments/cmi/callback"))) {
                return false;
            }
            if (uri != null && isStatelessAuthEndpoint(uri)) {
                return hardeningProperties.getCsrf().isStrictDoubleSubmit()
                        || request.getHeader(XSRF_HEADER_NAME) != null;
            }
            if (hardeningProperties.getCsrf().isStrictDoubleSubmit()) {
                return true;
            }
            return hasCookie(request, XSRF_COOKIE_NAME) || request.getHeader(XSRF_HEADER_NAME) != null;
        };
    }

    private static boolean isStatelessAuthEndpoint(String uri) {
        return uri.endsWith("/api/auth/login")
                || uri.endsWith("/api/auth/register")
                || uri.endsWith("/api/auth/refresh")
                || uri.endsWith("/api/auth/logout");
    }

    private static boolean hasCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        return Arrays.stream(cookies).anyMatch(c -> name.equals(c.getName()));
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(hardeningProperties.getCors().getAllowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "Accept",
                "Origin",
                "X-Requested-With",
                "X-XSRF-TOKEN",
                "Idempotency-Key"
        ));
        configuration.setExposedHeaders(List.of(
                "X-RateLimit-Limit",
                "X-RateLimit-Remaining",
                "Retry-After",
                "Content-Disposition"
        ));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(hardeningProperties.getCors().getMaxAgeSeconds());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
