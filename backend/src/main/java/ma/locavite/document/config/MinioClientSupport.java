package ma.locavite.document.config;

import io.minio.MinioClient;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Résout le client MinIO utilisé pour signer les URLs pré-signées destinées aux navigateurs.
 * Lorsque {@code minio.public-endpoint} diffère de {@code minio.endpoint} (ex. derrière Docker + Nginx),
 * les URLs sont signées avec l'hôte public sans nécessiter d'appel réseau depuis le conteneur backend.
 */
public final class MinioClientSupport {

    private static final String DEFAULT_REGION = "us-east-1";
    private static final Map<String, MinioClient> PUBLIC_CLIENTS = new ConcurrentHashMap<>();

    private MinioClientSupport() {
    }

    public static MinioClient resolvePresignClient(MinioClient defaultClient, MinioProperties properties) {
        if (properties == null) {
            return defaultClient;
        }
        String publicEndpoint = properties.getPublicEndpoint();
        if (publicEndpoint == null || publicEndpoint.isBlank()) {
            return defaultClient;
        }
        String normalizedPublic = stripTrailingSlash(publicEndpoint.trim());
        String normalizedInternal = properties.getEndpoint() != null
                ? stripTrailingSlash(properties.getEndpoint().trim())
                : "";
        if (Objects.equals(normalizedPublic, normalizedInternal)) {
            return defaultClient;
        }
        String cacheKey = normalizedPublic + "|" + properties.getAccessKey();
        return PUBLIC_CLIENTS.computeIfAbsent(cacheKey, key -> MinioClient.builder()
                .endpoint(normalizedPublic)
                .region(DEFAULT_REGION)
                .credentials(properties.getAccessKey(), properties.getSecretKey())
                .build());
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
