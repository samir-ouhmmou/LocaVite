package ma.locavite.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "security")
public class SecurityHardeningProperties {

    private boolean requireHttps = true;
    private boolean actuatorRequireAdmin = true;
    private boolean swaggerPublic = true;
    private Cors cors = new Cors();
    private RateLimit rateLimit = new RateLimit();
    private Csrf csrf = new Csrf();
    private Headers headers = new Headers();

    public boolean isRequireHttps() {
        return requireHttps;
    }

    public void setRequireHttps(boolean requireHttps) {
        this.requireHttps = requireHttps;
    }

    public boolean isActuatorRequireAdmin() {
        return actuatorRequireAdmin;
    }

    public void setActuatorRequireAdmin(boolean actuatorRequireAdmin) {
        this.actuatorRequireAdmin = actuatorRequireAdmin;
    }

    public boolean isSwaggerPublic() {
        return swaggerPublic;
    }

    public void setSwaggerPublic(boolean swaggerPublic) {
        this.swaggerPublic = swaggerPublic;
    }

    public Cors getCors() {
        return cors;
    }

    public void setCors(Cors cors) {
        this.cors = cors;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public Csrf getCsrf() {
        return csrf;
    }

    public void setCsrf(Csrf csrf) {
        this.csrf = csrf;
    }

    public Headers getHeaders() {
        return headers;
    }

    public void setHeaders(Headers headers) {
        this.headers = headers;
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of(
                "http://localhost:4200",
                "http://localhost:80",
                "https://locavite.duckdns.org",
                "http://locavite.duckdns.org",
                "https://locavite.ma",
                "https://www.locavite.ma",
                "https://staging.locavite.ma"
        ));
        private long maxAgeSeconds = 3600L;

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins != null ? new ArrayList<>(allowedOrigins) : new ArrayList<>();
        }

        public long getMaxAgeSeconds() {
            return maxAgeSeconds;
        }

        public void setMaxAgeSeconds(long maxAgeSeconds) {
            this.maxAgeSeconds = maxAgeSeconds;
        }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int authMaxRequestsPerMinute = 20;
        private int paymentMaxRequestsPerMinute = 20;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getAuthMaxRequestsPerMinute() {
            return authMaxRequestsPerMinute;
        }

        public void setAuthMaxRequestsPerMinute(int authMaxRequestsPerMinute) {
            this.authMaxRequestsPerMinute = authMaxRequestsPerMinute;
        }

        public int getPaymentMaxRequestsPerMinute() {
            return paymentMaxRequestsPerMinute;
        }

        public void setPaymentMaxRequestsPerMinute(int paymentMaxRequestsPerMinute) {
            this.paymentMaxRequestsPerMinute = paymentMaxRequestsPerMinute;
        }
    }

    public static class Csrf {
        private boolean enabled = true;
        private boolean strictDoubleSubmit = false;
        private boolean originCheckEnabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isStrictDoubleSubmit() {
            return strictDoubleSubmit;
        }

        public void setStrictDoubleSubmit(boolean strictDoubleSubmit) {
            this.strictDoubleSubmit = strictDoubleSubmit;
        }

        public boolean isOriginCheckEnabled() {
            return originCheckEnabled;
        }

        public void setOriginCheckEnabled(boolean originCheckEnabled) {
            this.originCheckEnabled = originCheckEnabled;
        }
    }

    public static class Headers {
        private String contentSecurityPolicy =
                "default-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'";
        private String permissionsPolicy = "geolocation=(), microphone=(), camera=(), payment=(self)";

        public String getContentSecurityPolicy() {
            return contentSecurityPolicy;
        }

        public void setContentSecurityPolicy(String contentSecurityPolicy) {
            this.contentSecurityPolicy = contentSecurityPolicy;
        }

        public String getPermissionsPolicy() {
            return permissionsPolicy;
        }

        public void setPermissionsPolicy(String permissionsPolicy) {
            this.permissionsPolicy = permissionsPolicy;
        }
    }
}
