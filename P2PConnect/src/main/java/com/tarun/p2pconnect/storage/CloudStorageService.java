package com.tarun.p2pconnect.storage;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Everything that talks to Amazon S3 (or an S3-compatible server like MinIO) lives here.
 *
 * KEY IDEA - pre-signed URLs:
 *   The server never uploads or downloads file bytes itself. It creates a temporary signed link
 *   ("anyone holding this link may PUT/GET this one object for the next 15 minutes") and the
 *   BROWSER talks to S3 directly. Our server stays light and never holds the file.
 */
@Slf4j
@Service
public class CloudStorageService {

    private final String bucket;
    private final String region;
    private final Duration presignDuration;
    private final List<String> allowedOrigins;
    private final S3Client s3;          // null if storage isn't configured yet
    private final S3Presigner presigner;

    public CloudStorageService(@Value("${storage.s3.endpoint:}") String endpoint,
                               @Value("${storage.s3.region}") String region,
                               @Value("${storage.s3.bucket}") String bucket,
                               @Value("${storage.s3.access-key:}") String accessKey,
                               @Value("${storage.s3.secret-key:}") String secretKey,
                               @Value("${storage.s3.path-style:false}") boolean pathStyle,
                               @Value("${storage.s3.allowed-origins}") String allowedOrigins,
                               @Value("${files.presign-minutes:15}") long presignMinutes) {
        this.bucket = bucket;
        this.region = region;
        this.presignDuration = Duration.ofMinutes(presignMinutes);
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(o -> !o.isEmpty()).toList();

        boolean configured = !bucket.isBlank() && !accessKey.isBlank() && !secretKey.isBlank();
        if (!configured) {
            log.warn("Cloud storage is NOT configured (S3_BUCKET / S3_ACCESS_KEY / S3_SECRET_KEY in .env). "
                    + "Direct WebRTC transfers still work; offline delivery is disabled.");
            this.s3 = null;
            this.presigner = null;
            return;
        }

        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        var s3Config = S3Configuration.builder().pathStyleAccessEnabled(pathStyle).build();

        var clientBuilder = S3Client.builder()
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Config);
        var presignerBuilder = S3Presigner.builder()
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Config);

        // MinIO / AIStor / other S3-compatible servers have their own address
        if (!endpoint.isBlank()) {
            clientBuilder.endpointOverride(URI.create(endpoint));
            presignerBuilder.endpointOverride(URI.create(endpoint));
        }
        this.s3 = clientBuilder.build();
        this.presigner = presignerBuilder.build();
    }

    public boolean isConfigured() {
        return s3 != null;
    }

    /** On startup: make sure the bucket exists and allows the browser to upload/download. */
    @EventListener(ApplicationReadyEvent.class)
    public void prepareBucket() {
        if (!isConfigured()) return;
        try {
            try {
                s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
            } catch (NoSuchBucketException e) {
                CreateBucketRequest.Builder create = CreateBucketRequest.builder().bucket(bucket);
                // Amazon requires the region to be stated for every region except us-east-1
                if (!"us-east-1".equals(region)) {
                    create.createBucketConfiguration(CreateBucketConfiguration.builder()
                            .locationConstraint(region).build());
                }
                s3.createBucket(create.build());
                log.info("Created bucket '{}'", bucket);
            }
            applyCors();
            log.info("Cloud storage ready: bucket '{}'", bucket);
        } catch (Exception e) {
            log.error("Cloud storage is configured but not reachable: {}", e.getMessage());
        }
    }

    /**
     * CORS: the browser (http://localhost:5173) uploads straight to S3, a DIFFERENT address.
     * Browsers block that unless the bucket says "requests from this origin are allowed".
     */
    private void applyCors() {
        try {
            CORSRule rule = CORSRule.builder()
                    .allowedOrigins(allowedOrigins)
                    .allowedMethods("GET", "PUT", "HEAD")
                    .allowedHeaders("*")
                    .exposeHeaders("ETag")
                    .maxAgeSeconds(3000)
                    .build();
            s3.putBucketCors(PutBucketCorsRequest.builder()
                    .bucket(bucket)
                    .corsConfiguration(CORSConfiguration.builder().corsRules(rule).build())
                    .build());
        } catch (Exception e) {
            // Some local S3 servers allow all origins by default and don't support this call
            log.warn("Could not set bucket CORS ({}). If browser uploads fail, configure CORS on the bucket.", e.getMessage());
        }
    }

    /** Signed link that lets the SENDER'S BROWSER upload exactly one object. */
    public String presignUpload(String key, String contentType) {
        requireConfigured();
        PutObjectRequest put = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)   // the browser must send the same Content-Type
                .build();
        return presigner.presignPutObject(PutObjectPresignRequest.builder()
                        .signatureDuration(presignDuration)
                        .putObjectRequest(put)
                        .build())
                .url().toString();
    }

    /** Signed link that lets the RECEIVER'S BROWSER download exactly one object. */
    public String presignDownload(String key, String fileName) {
        requireConfigured();
        GetObjectRequest get = GetObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .responseContentDisposition("attachment; filename=\"" + fileName.replace("\"", "") + "\"")
                .build();
        return presigner.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(presignDuration)
                        .getObjectRequest(get)
                        .build())
                .url().toString();
    }

    /** Size of a stored object, or empty if it doesn't exist (used to confirm an upload really happened). */
    public Optional<Long> objectSize(String key) {
        requireConfigured();
        try {
            return Optional.of(s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build()).contentLength());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) return Optional.empty();
            throw e;
        }
    }

    /** Delete an object. Returns false if it failed (the cleanup job will try again later). */
    public boolean delete(String key) {
        if (!isConfigured()) return false;
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
            log.info("Deleted '{}' from storage", key);
            return true;
        } catch (Exception e) {
            log.warn("Could not delete '{}': {}", key, e.getMessage());
            return false;
        }
    }

    public long presignSeconds() {
        return presignDuration.toSeconds();
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new IllegalStateException("Cloud storage is not configured");
        }
    }

    @PreDestroy
    void close() {
        if (s3 != null) s3.close();
        if (presigner != null) presigner.close();
    }
}
