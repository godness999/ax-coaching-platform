package com.axcoaching.backend.product.service;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.product.entity.ProductImage.StoredFile;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ProductImageFiles {
    private static final Logger log = LoggerFactory.getLogger(ProductImageFiles.class);
    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SIDE = 10_000;
    private static final long MAX_PIXELS = 40_000_000;
    private static final Pattern STORAGE_KEY = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private final String configuredRoot;

    public ProductImageFiles(@Value("${product.images.storage-root:}") String configuredRoot) {
        this.configuredRoot = configuredRoot;
    }

    record CheckedFile(byte[] bytes, String filename, String contentType, String sha256) {}

    CheckedFile inspect(MultipartFile file) {
        String filename = file.getOriginalFilename();
        if (BlankText.isBlank(filename) || filename.length() > 255 || filename.codePoints().anyMatch(
                c -> Character.isISOControl(c) || c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE)) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }
        byte[] bytes;
        try (var input = file.getInputStream()) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        } catch (IOException exception) {
            throw new ApiException(ErrorCode.INVALID_IMAGE);
        }
        if (bytes.length > MAX_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }
        if (bytes.length == 0) {
            throw new ApiException(ErrorCode.INVALID_IMAGE);
        }
        String type = decode(bytes);
        return new CheckedFile(bytes, filename, type, ProductCreationHash.sha256(bytes));
    }

    private static String decode(byte[] bytes) {
        String format;
        if (matches(bytes, 0, 0xff, 0xd8)) {
            format = "jpeg";
        } else if (matches(bytes, 0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) {
            if (!matches(bytes, bytes.length - 12, 0, 0, 0, 0, 'I', 'E', 'N', 'D', 0xae, 0x42, 0x60, 0x82)) {
                throw new ApiException(ErrorCode.INVALID_IMAGE);
            }
            format = "png";
        } else if (matches(bytes, 0, 'R', 'I', 'F', 'F') && matches(bytes, 8, 'W', 'E', 'B', 'P')) {
            long riffLength = Integer.toUnsignedLong(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
            if (riffLength + 8 != bytes.length) {
                throw new ApiException(ErrorCode.INVALID_IMAGE);
            }
            format = "webp";
        } else {
            throw new ApiException(ErrorCode.UNSUPPORTED_MEDIA_TYPE);
        }
        var readers = ImageIO.getImageReadersByFormatName(format);
        if (!readers.hasNext()) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        var reader = readers.next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, false, true);
            reader.addIIOReadWarningListener((source, warning) -> {
                throw new ApiException(ErrorCode.INVALID_IMAGE);
            });
            int frames = reader.getNumImages(true);
            if (frames < 1) {
                throw new ApiException(ErrorCode.INVALID_IMAGE);
            }
            for (int i = 0; i < frames; i++) {
                int width = reader.getWidth(i);
                int height = reader.getHeight(i);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE
                        || (long) width * height > MAX_PIXELS || reader.read(i) == null) {
                    throw new ApiException(ErrorCode.INVALID_IMAGE);
                }
            }
            return "image/" + format;
        } catch (IOException | IndexOutOfBoundsException | IllegalArgumentException exception) {
            throw new ApiException(ErrorCode.INVALID_IMAGE);
        } finally {
            reader.dispose();
        }
    }

    private static boolean matches(byte[] bytes, int offset, int... signature) {
        if (offset < 0 || bytes.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (Byte.toUnsignedInt(bytes[offset + i]) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    StoredFile save(CheckedFile file) {
        String key = UUID.randomUUID().toString();
        Path path = resolve(key);
        boolean created = false;
        try (var output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            created = true;
            output.write(file.bytes());
        } catch (IOException exception) {
            if (created) {
                discard(key);
            }
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        return new StoredFile(key, file.filename(), file.contentType(), file.bytes().length);
    }

    byte[] read(StoredFile file) {
        if (file.byteSize() < 1 || file.byteSize() > MAX_BYTES) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        Path path = resolve(file.storageKey());
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes((int) file.byteSize() + 1);
            if (bytes.length != file.byteSize()) {
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
            }
            return bytes;
        } catch (IOException exception) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    void discard(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException | ApiException exception) {
            log.warn("Could not discard an unreferenced photo file");
        }
    }

    List<String> expiredKeys(Instant cutoff) {
        if (configuredRoot.isBlank()) {
            return List.of();
        }
        var keys = new ArrayList<String>();
        try (var entries = Files.newDirectoryStream(root(),
                path -> STORAGE_KEY.matcher(path.getFileName().toString()).matches())) {
            for (Path entry : entries) {
                try {
                    var attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attributes.isRegularFile() && attributes.creationTime().toInstant().isBefore(cutoff)) {
                        keys.add(entry.getFileName().toString());
                    }
                } catch (java.nio.file.NoSuchFileException ignored) {
                    // A failed request may have discarded its file during the scan.
                }
            }
        } catch (IOException exception) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        return keys;
    }

    private Path resolve(String key) {
        if (!STORAGE_KEY.matcher(key).matches()) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        return root().resolve(key);
    }

    private Path root() {
        try {
            if (configuredRoot.isBlank()) {
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
            }
            Path configured = Path.of(configuredRoot);
            if (!configured.isAbsolute()) {
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
            }
            Path root = configured.normalize();
            if (!root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
            }
            return root;
        } catch (IOException | java.nio.file.InvalidPathException exception) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }

}
