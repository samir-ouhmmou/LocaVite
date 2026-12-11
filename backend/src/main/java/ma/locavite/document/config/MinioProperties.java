package ma.locavite.document.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "minio")
public class MinioProperties {

    private String endpoint = "http://localhost:9000";
    private String publicEndpoint;
    private String accessKey = "locavite";
    private String secretKey = "locavite_dev_password";
    private String bucket = "locavite-documents";
    private String vehiclesBucket = "locavite-vehicles";
    private String contractsBucket = "locavite-contracts";
    private String invoicesBucket = "locavite-invoices";
    private String historyBucket = "locavite-history-docs";
    private String exportsBucket = "locavite-exports";
    private boolean initBucket = true;
    private boolean sseEnabled = true;

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getPublicEndpoint() {
        return publicEndpoint;
    }

    public void setPublicEndpoint(String publicEndpoint) {
        this.publicEndpoint = publicEndpoint;
    }

    public String getAccessKey() {
        return accessKey;
    }

    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getVehiclesBucket() {
        return vehiclesBucket;
    }

    public void setVehiclesBucket(String vehiclesBucket) {
        this.vehiclesBucket = vehiclesBucket;
    }

    public String getContractsBucket() {
        return contractsBucket;
    }

    public void setContractsBucket(String contractsBucket) {
        this.contractsBucket = contractsBucket;
    }

    public String getInvoicesBucket() {
        return invoicesBucket;
    }

    public void setInvoicesBucket(String invoicesBucket) {
        this.invoicesBucket = invoicesBucket;
    }

    public String getHistoryBucket() {
        return historyBucket;
    }

    public void setHistoryBucket(String historyBucket) {
        this.historyBucket = historyBucket;
    }

    public String getExportsBucket() {
        return exportsBucket;
    }

    public void setExportsBucket(String exportsBucket) {
        this.exportsBucket = exportsBucket;
    }

    public boolean isInitBucket() {
        return initBucket;
    }

    public void setInitBucket(boolean initBucket) {
        this.initBucket = initBucket;
    }

    public boolean isSseEnabled() {
        return sseEnabled;
    }

    public void setSseEnabled(boolean sseEnabled) {
        this.sseEnabled = sseEnabled;
    }
}
