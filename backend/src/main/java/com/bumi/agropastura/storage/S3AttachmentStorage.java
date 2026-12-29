package com.bumi.agropastura.storage;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

/** A private bucket on any S3-compatible service, Supabase Storage included. */
public class S3AttachmentStorage implements AttachmentStorage {

    private final S3Client client;
    private final String bucket;

    public S3AttachmentStorage(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    @Override
    public String provider() {
        return "s3";
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        String clean = AttachmentStorage.sanitizeKey(key);
        client.putObject(PutObjectRequest.builder().bucket(bucket).key(clean).contentType(contentType).build(),
                RequestBody.fromBytes(bytes));
    }

    @Override
    public void put(String key, Path staged, String contentType) {
        String clean = AttachmentStorage.sanitizeKey(key);
        client.putObject(PutObjectRequest.builder().bucket(bucket).key(clean).contentType(contentType).build(), staged);
    }

    @Override
    public Optional<InputStream> open(String key) {
        String clean = AttachmentStorage.sanitizeKey(key);
        try {
            return Optional.ofNullable(client.getObject(GetObjectRequest.builder().bucket(bucket).key(clean).build()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public boolean delete(String key) {
        String clean = AttachmentStorage.sanitizeKey(key);
        client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(clean).build());
        return true;
    }

    @Override
    public boolean exists(String key) {
        String clean = AttachmentStorage.sanitizeKey(key);
        try {
            client.headObject(HeadObjectRequest.builder().bucket(bucket).key(clean).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        }
    }
}
