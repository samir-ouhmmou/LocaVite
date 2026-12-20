package ma.locavite.auth.config;

import jakarta.servlet.http.Cookie;
import ma.locavite.common.exception.GlobalExceptionHandler;
import ma.locavite.common.security.SensitiveEndpointRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "security.rate-limit.enabled=true",
        "security.rate-limit.auth-max-requests-per-minute=3",
        "security.rate-limit.payment-max-requests-per-minute=3"
})
class SecurityHardeningIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SensitiveEndpointRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter.reset();
    }

    @Test
    @DisplayName("Émet les en-têtes de sécurité HTTP obligatoires (CSP, X-Frame-Options, nosniff, Referrer-Policy, HSTS)")
    void shouldEmitAllSecurityHeaders() throws Exception {
        mockMvc.perform(get("/actuator/health").secure(true))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Permissions-Policy", containsString("geolocation=()")))
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")));
    }

    @Test
    @DisplayName("Applique un CORS strict : autorise l'origine configurée et rejette une origine tierce")
    void shouldEnforceStrictCors() throws Exception {
        mockMvc.perform(options("/api/brands")
                        .header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));

        mockMvc.perform(options("/api/brands")
                        .header("Origin", "https://evil-attacker.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    @DisplayName("Protection CSRF active : émission XSRF-TOKEN, rejet cross-origin et rejet token invalide")
    void shouldEnforceCsrfDefenseInDepth() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();

        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrfCookie).isNotNull();

        // Requête cross-origin bloquée par CsrfOriginCheckFilter
        mockMvc.perform(post("/api/auth/login")
                        .header("Origin", "https://evil-attacker.example")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"test@example.com\",\"password\":\"Password123\"}"))
                .andExpect(status().isForbidden());

        // Requête portant le cookie XSRF-TOKEN sans en-tête X-XSRF-TOKEN valide bloquée (403)
        mockMvc.perform(post("/api/auth/login")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", "invalid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"test@example.com\",\"password\":\"Password123\"}"))
                .andExpect(status().isForbidden());

        // Requête same-origin sur /api/auth/login portant uniquement un cookie XSRF-TOKEN sans header X-XSRF-TOKEN ne doit pas être bloquée par CSRF (401 car identifiants fictifs)
        mockMvc.perform(post("/api/auth/login")
                        .cookie(xsrfCookie)
                        .header("Origin", "https://locavite.duckdns.org")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"test@example.com\",\"password\":\"Password123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Rate limiting sur /api/auth/login et /api/payments/** retourne 429 Too Many Requests")
    void shouldRateLimitAuthAndPaymentEndpoints() throws Exception {
        String payload = "{\"email\":\"rate@example.com\",\"password\":\"Password123\"}";
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .with(req -> { req.setRemoteAddr("10.10.10.99"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("10.10.10.99"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"));

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get("/api/payments/nonexistent")
                            .with(req -> { req.setRemoteAddr("10.10.10.88"); return req; }))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(get("/api/payments/nonexistent")
                        .with(req -> { req.setRemoteAddr("10.10.10.88"); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"));
    }

    @Test
    @DisplayName("Gestion des erreurs sans fuite d'information technique sur JSON malformé ou exception 500")
    void shouldNotLeakInternalDetailsOnErrors() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", not(containsString("Jackson"))))
                .andExpect(jsonPath("$.message", not(containsString("JsonParseException"))));

        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ResponseEntity<Map<String, Object>> response = handler.handleGeneralException(
                new RuntimeException("SELECT secret_key FROM pg_internal WHERE password='leak'"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).isNotNull();
        String message = String.valueOf(response.getBody().get("message"));
        assertThat(message).doesNotContain("secret_key").doesNotContain("pg_internal").doesNotContain("leak");
        assertThat(message).contains("Référence :");
    }
}
