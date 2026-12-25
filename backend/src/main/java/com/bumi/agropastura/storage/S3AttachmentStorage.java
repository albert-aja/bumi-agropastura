package com.bumi.agropastura.storage;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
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
    public void put(String key, Path staged, String contentType) {
        client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).build(), staged);
    }

    @Override
    public Optional<InputStream> open(String key) {
        try {
            return Optional.ofNullable(client.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }
}
