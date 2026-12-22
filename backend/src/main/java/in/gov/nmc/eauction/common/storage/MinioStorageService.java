package in.gov.nmc.eauction.common.storage;

import in.gov.nmc.eauction.common.crypto.CryptoService;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class MinioStorageService {
    private static final Logger log = LoggerFactory.getLogger(MinioStorageService.class);

    private final MinioClient client;
    private final CryptoService crypto;
    private final String kycBucket;
    private final String allotmentBucket;

    public MinioStorageService(
            CryptoService crypto,
            @Value("${app.minio.endpoint}") String endpoint,
            @Value("${app.minio.access-key}") String accessKey,
            @Value("${app.minio.secret-key}") String secretKey,
            @Value("${app.minio.kyc-bucket}") String kycBucket,
            @Value("${app.minio.allotment-bucket}") String allotmentBucket) {
        this.crypto = crypto;
        this.kycBucket = kycBucket;
        this.allotmentBucket = allotmentBucket;
        this.client = MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureBuckets() {
        for (String bucket : List.of(kycBucket, allotmentBucket)) {
            try {
                boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
                if (!exists) {
                    client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                    log.info("Created MinIO bucket: {}", bucket);
                }
            } catch (Exception ex) {
                log.warn("MinIO bucket check skipped ({}): {}", bucket, ex.getMessage());
            }
        }
    }

    public List<String> verifyBuckets() throws Exception {
        boolean kycOk = client.bucketExists(BucketExistsArgs.builder().bucket(kycBucket).build());
        boolean allotOk = client.bucketExists(BucketExistsArgs.builder().bucket(allotmentBucket).build());
        if (!kycOk || !allotOk) {
            throw new IllegalStateException("Required MinIO buckets missing");
        }
        return List.of(kycBucket, allotmentBucket);
    }

    public String getKycBucket() {
        return kycBucket;
    }

    public String getAllotmentBucket() {
        return allotmentBucket;
    }

    public void putEncryptedObject(String bucket, String objectKey, byte[] plainBytes, String contentType)
            throws Exception {
        byte[] encrypted = crypto.encryptBytes(plainBytes);
        try (ByteArrayInputStream bais = new ByteArrayInputStream(encrypted)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(bais, encrypted.length, -1)
                    .contentType(contentType != null ? contentType : "application/octet-stream")
                    .build());
        }
    }

    public byte[] getDecryptedObject(String bucket, String objectKey) throws Exception {
        try (InputStream is = client.getObject(GetObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .build())) {
            return crypto.decryptBytes(is.readAllBytes());
        }
    }
}

