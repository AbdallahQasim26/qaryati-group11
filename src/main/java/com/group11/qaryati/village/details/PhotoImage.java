package com.group11.qaryati.village.details;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.Semaphore;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

final class PhotoImage {
    static final int MAX_UPLOAD = 4_000_000;
    private static final Semaphore DECODERS = new Semaphore(2);
    record Asset(String key, byte[] full, byte[] thumbnail) {}

    private PhotoImage() {}

    static Asset prepare(MultipartFile file) {
        if (file == null || file.isEmpty()) throw invalid("A photograph is required");
        if (file.getSize() > MAX_UPLOAD)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Photograph exceeds 4 MB");
        if (!DECODERS.tryAcquire())
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Image processing is busy. Try again shortly.");
        try (var source = file.getInputStream();
             var input = new MemoryCacheImageInputStream(source)) {
            String format = signature(input);
            input.seek(0);
            var reader = ImageIO.getImageReadersByFormatName(format).next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 9000 || height > 9000 || (long) width * height > 20_000_000)
                    throw invalid("Photograph dimensions exceed the limit");
                var params = reader.getDefaultReadParam();
                int sample = Math.max(1, Math.max(width, height) / 1600);
                params.setSourceSubsampling(sample, sample, 0, 0);
                var image = reader.read(0, params);
                byte[] full = jpeg(resize(image, 1600), 1_048_576);
                byte[] thumbnail = jpeg(resize(image, 360), 131_072);
                return new Asset(checksum(full), full, thumbnail);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException failure) {
            throw invalid("Unreadable JPEG or PNG photograph");
        } finally {
            DECODERS.release();
        }
    }

    static Asset packaged(String key) {
        if (key==null || !key.matches("[a-f0-9]{64}")) throw invalid("Invalid catalog photograph");
        String path="/static/images/localities/"+key;
        try (var full=PhotoImage.class.getResourceAsStream(path+".jpg");
             var thumbnail=PhotoImage.class.getResourceAsStream(path+"-330.jpg")) {
            if (full==null || thumbnail==null) throw invalid("Catalog photograph resources are unavailable");
            byte[] body=full.readNBytes(1_048_577), small=thumbnail.readNBytes(131_073);
            if (body.length>1_048_576 || small.length>131_072 || !checksum(body).equals(key))
                throw invalid("Catalog photograph resources failed verification");
            return new Asset(key,body,small);
        } catch(IOException failure) {
            throw invalid("Catalog photograph resources are unavailable");
        }
    }

    private static String signature(MemoryCacheImageInputStream input) throws IOException {
        long magic = input.readLong();
        if (magic == 0x89504e470d0a1a0aL) return "PNG";
        if ((magic >>> 40) == 0xffd8ffL) return "JPEG";
        throw invalid("Only JPEG and PNG photographs are supported");
    }

    private static BufferedImage resize(BufferedImage source, int dimension) {
        double ratio = Math.min(1d, (double) dimension / Math.max(source.getWidth(), source.getHeight()));
        var image = new BufferedImage(Math.max(1, (int)Math.round(source.getWidth() * ratio)),
                Math.max(1, (int)Math.round(source.getHeight() * ratio)), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(source, 0, 0, image.getWidth(), image.getHeight(), null);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static byte[] jpeg(BufferedImage image, int budget) throws IOException {
        for (float quality : new float[]{.84f, .69f, .54f}) {
            var writer = ImageIO.getImageWritersByFormatName("JPEG").next();
            var bytes = new ByteArrayOutputStream();
            try (var output = new MemoryCacheImageOutputStream(bytes)) {
                writer.setOutput(output);
                var params = writer.getDefaultWriteParam();
                params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                params.setCompressionQuality(quality);
                // Re-encode pixels only. Input filenames, EXIF and ancillary chunks never enter storage.
                writer.write(null, new IIOImage(image, null, null), params);
                output.flush();
            } finally {
                writer.dispose();
            }
            if (bytes.size() <= budget) return bytes.toByteArray();
        }
        throw invalid("Photograph cannot be optimized within the storage limit");
    }

    private static String checksum(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
