package ma.locavite.document.config;

import io.minio.MinioClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

class MinioClientSupportTest {

    @Test
    @DisplayName("Retourne le client par défaut si publicEndpoint est absent")
    void returnsDefaultClientWhenPublicEndpointBlank() {
        MinioClient fallback = Mockito.mock(MinioClient.class);
        MinioProperties props = new MinioProperties();
        props.setEndpoint("http://minio:9000");
        props.setPublicEndpoint("  ");

        assertThat(MinioClientSupport.resolvePresignClient(fallback, props)).isSameAs(fallback);
    }

    @Test
    @DisplayName("Retourne le client par défaut si publicEndpoint est identique à endpoint")
    void returnsDefaultClientWhenPublicEndpointMatchesInternal() {
        MinioClient fallback = Mockito.mock(MinioClient.class);
        MinioProperties props = new MinioProperties();
        props.setEndpoint("http://minio:9000/");
        props.setPublicEndpoint("http://minio:9000");

        assertThat(MinioClientSupport.resolvePresignClient(fallback, props)).isSameAs(fallback);
    }

    @Test
    @DisplayName("Retourne un client dédié mis en cache lorsque publicEndpoint diffère")
    void returnsCachedPublicClientWhenPublicEndpointDiffers() {
        MinioClient fallback = Mockito.mock(MinioClient.class);
        MinioProperties props = new MinioProperties();
        props.setEndpoint("http://minio:9000");
        props.setPublicEndpoint("http://16.192.93.0");
        props.setAccessKey("locavite");
        props.setSecretKey("locavite_secret_123456");

        MinioClient resolved1 = MinioClientSupport.resolvePresignClient(fallback, props);
        MinioClient resolved2 = MinioClientSupport.resolvePresignClient(fallback, props);

        assertThat(resolved1).isNotSameAs(fallback);
        assertThat(resolved1).isSameAs(resolved2);
    }
}
