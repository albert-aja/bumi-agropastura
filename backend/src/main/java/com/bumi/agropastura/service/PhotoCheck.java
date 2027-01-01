package com.bumi.agropastura.service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

/**
 * Checks magic bytes against the claimed content type and validates image dimensions
 * from the header only (no full decode), rejecting decompression bombs over 50 MP.
 */
public final class PhotoCheck {

    static final long MAX_PIXELS = 50_000_000L;

    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private PhotoCheck() {
    }

    public static void require(byte[] bytes, String contentType) {
        if (contentType == null) {
            throw new NotAPhotoException("unsupported image type");
        }
        String type = contentType.toLowerCase();
        boolean expectJpeg = type.equals("image/jpeg") || type.equals("image/jpg");
        boolean expectPng = type.equals("image/png");
        if (!expectJpeg && !expectPng) {
            throw new NotAPhotoException("only JPEG and PNG photos are allowed");
        }
        if (bytes == null) {
            throw new NotAPhotoException("photo file cannot be read");
        }
        int read = Math.min(bytes.length, 8);
        if (expectJpeg && !startsWith(bytes, read, JPEG_MAGIC)) {
            throw new NotAPhotoException("file content does not match image/jpeg");
        }
        if (expectPng && !startsWith(bytes, read, PNG_MAGIC)) {
            throw new NotAPhotoException("file content does not match image/png");
        }
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (iis == null) {
                throw new NotAPhotoException("file is not a readable image");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new NotAPhotoException("file is not a supported image format");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new NotAPhotoException("image dimensions are invalid");
                }
                if ((long) width * (long) height > MAX_PIXELS) {
                    throw new NotAPhotoException("image exceeds 50 million pixels");
                }
            } finally {
                reader.dispose();
            }
        } catch (NotAPhotoException e) {
            throw e;
        } catch (Exception e) {
            throw new NotAPhotoException("image header is invalid");
        }
    }

    public static void require(Path file, String contentType) {
        if (contentType == null) {
            throw new NotAPhotoException("unsupported image type");
        }
        String type = contentType.toLowerCase();
        boolean expectJpeg = type.equals("image/jpeg") || type.equals("image/jpg");
        boolean expectPng = type.equals("image/png");
        if (!expectJpeg && !expectPng) {
            throw new NotAPhotoException("only JPEG and PNG photos are allowed");
        }

        byte[] header = new byte[8];
        int read;
        try (InputStream in = Files.newInputStream(file)) {
            read = in.readNBytes(header, 0, header.length);
        } catch (IOException e) {
            throw new NotAPhotoException("photo file cannot be read");
        }

        if (expectJpeg && !startsWith(header, read, JPEG_MAGIC)) {
            throw new NotAPhotoException("file content does not match image/jpeg");
        }
        if (expectPng && !startsWith(header, read, PNG_MAGIC)) {
            throw new NotAPhotoException("file content does not match image/png");
        }

        try (ImageInputStream iis = ImageIO.createImageInputStream(file.toFile())) {
            if (iis == null) {
                throw new NotAPhotoException("file is not a readable image");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new NotAPhotoException("file is not a supported image format");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new NotAPhotoException("image dimensions are invalid");
                }
                if ((long) width * (long) height > MAX_PIXELS) {
                    throw new NotAPhotoException("image exceeds 50 million pixels");
                }
            } finally {
                reader.dispose();
            }
        } catch (NotAPhotoException e) {
            throw e;
        } catch (Exception e) {
            throw new NotAPhotoException("image header is invalid");
        }
    }

    private static boolean startsWith(byte[] data, int length, byte[] magic) {
        if (length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) {
            if (data[i] != magic[i]) return false;
        }
        return true;
    }
}
