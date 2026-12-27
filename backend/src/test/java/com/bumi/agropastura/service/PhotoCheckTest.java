package com.bumi.agropastura.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

class PhotoCheckTest {

    @TempDir Path dir;

    @Test
    void acceptsRealJpegAndPng() throws Exception {
        BufferedImage img = new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB);
        Path jpg = dir.resolve("ok.jpg");
        Path png = dir.resolve("ok.png");
        assertTrue(ImageIO.write(img, "jpg", jpg.toFile()));
        assertTrue(ImageIO.write(img, "png", png.toFile()));

        assertDoesNotThrow(() -> PhotoCheck.require(jpg, "image/jpeg"));
        assertDoesNotThrow(() -> PhotoCheck.require(png, "image/png"));
    }

    @Test
    void refusesTextNamedAsJpeg() throws Exception {
        Path fake = dir.resolve("fake.jpg");
        Files.writeString(fake, "not an image", StandardCharsets.UTF_8);
        assertThrows(NotAPhotoException.class, () -> PhotoCheck.require(fake, "image/jpeg"));
    }

    @Test
    void refusesPngSentAsJpeg() throws Exception {
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        Path png = dir.resolve("real.png");
        assertTrue(ImageIO.write(img, "png", png.toFile()));
        assertThrows(NotAPhotoException.class, () -> PhotoCheck.require(png, "image/jpeg"));
    }

    @Test
    void refusesHugeDimensionsWithoutDecoding() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        byte[] ihdr = ByteBuffer.allocate(13)
                .putInt(30_000)
                .putInt(30_000)
                .put((byte) 8)
                .put((byte) 2)
                .put((byte) 0)
                .put((byte) 0)
                .put((byte) 0)
                .array();
        out.write(ByteBuffer.allocate(4).putInt(ihdr.length).array());
        byte[] type = "IHDR".getBytes(StandardCharsets.US_ASCII);
        out.write(type);
        out.write(ihdr);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(ihdr);
        out.write(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());

        Path bomb = dir.resolve("bomb.png");
        Files.write(bomb, out.toByteArray());
        NotAPhotoException ex = assertThrows(NotAPhotoException.class, () -> PhotoCheck.require(bomb, "image/png"));
        assertTrue(ex.getMessage().contains("50 million"));
    }
}
