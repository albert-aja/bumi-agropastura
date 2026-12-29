package com.bumi.agropastura.storage;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code bumi.attachments.backend} (or legacy {@code bumi.attachments.storage}) picks where new photos go.
 * Remote stores are also registered whenever fully configured, so rows written there stay readable after switching.
 */
@Configuration
public class AttachmentStorageConfig {

    private static final String PREFIX = "bumi.attachments.s3.";
    private static final List<String> S3_KEYS = List.of("endpoint", "region", "bucket", "access-key", "secret-key");

    @Bean
    AttachmentStores attachmentStores(Environment env) {
        String selected = env.getProperty("bumi.attachments.backend",
                env.getProperty("bumi.attachments.storage", "local")).strip();
        Map<String, AttachmentStorage> stores = new HashMap<>();
        stores.put("local", new LocalAttachmentStorage(
                Path.of(env.getProperty("bumi.attachments.dir", "data/attachments"))));

        String sbUrl = firstNonBlank(
                env.getProperty("bumi.attachments.supabase-url", ""),
                env.getProperty("bumi.security.supabase-url", ""));
        String sbKey = env.getProperty("bumi.attachments.supabase-service-key", "").strip();
        String sbBucket = env.getProperty("bumi.attachments.supabase-bucket", "bumi-attachments").strip();
        List<String> sbMissing = new ArrayList<>();
        if (sbUrl.isBlank()) sbMissing.add("bumi.attachments.supabase-url");
        if (sbKey.isBlank()) sbMissing.add("bumi.attachments.supabase-service-key");
        if (sbBucket.isBlank()) sbMissing.add("bumi.attachments.supabase-bucket");
        if (sbMissing.isEmpty()) {
            stores.put("supabase", new SupabaseAttachmentStorage(sbUrl, sbKey, sbBucket));
        }

        List<String> s3Missing = S3_KEYS.stream()
                .filter(k -> env.getProperty(PREFIX + k, "").isBlank())
                .map(k -> PREFIX + k)
                .toList();
        if (s3Missing.isEmpty()) stores.put("s3", s3(env));

        if (!selected.equals("local") && !selected.equals("supabase") && !selected.equals("s3")) {
            throw new IllegalStateException(
                    "bumi.attachments.backend must be local, supabase, or s3, not " + selected);
        }
        if (selected.equals("supabase") && !sbMissing.isEmpty()) {
            throw new IllegalStateException("supabase attachment storage needs: " + String.join(", ", sbMissing));
        }
        if (selected.equals("s3") && !s3Missing.isEmpty()) {
            throw new IllegalStateException("s3 attachment storage needs: " + String.join(", ", s3Missing));
        }
        return new AttachmentStores(stores.get(selected), Map.copyOf(stores));
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a.strip();
        return b == null ? "" : b.strip();
    }

    private static S3AttachmentStorage s3(Environment env) {
        S3Client client = S3Client.builder()
                .endpointOverride(URI.create(env.getProperty(PREFIX + "endpoint")))
                .region(Region.of(env.getProperty(PREFIX + "region")))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                        env.getProperty(PREFIX + "access-key"), env.getProperty(PREFIX + "secret-key"))))
                .forcePathStyle(true)
                // Supabase Storage and others refuse the optional checksums; the upload is already SHA-256 checked
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
        return new S3AttachmentStorage(client, env.getProperty(PREFIX + "bucket"));
    }
}
