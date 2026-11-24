package com.axcoaching.backend.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.ProductImage.StoredFile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class ProductImageFilesTest {
    @TempDir Path root;

    @Test
    void detectsActualFormatAndStoresUnderServerKey() throws Exception {
        var files = new ProductImageFiles(root.toString());
        for (String format : new String[]{"png", "jpeg"}) {
            byte[] bytes = encode(format, 2);
            var checked = files.inspect(new MockMultipartFile("file", "../original.jpg", "image/gif", bytes));
            assertThat(checked.contentType()).isEqualTo("image/" + format);
            StoredFile file = files.save(checked);
            assertThat(file.storageKey()).matches("[a-f0-9-]{36}");
            assertThat(file.originalFilename()).isEqualTo("../original.jpg");
            assertThat(files.read(file)).isEqualTo(bytes);
            files.discard(file.storageKey());
            assertThat(root.resolve(file.storageKey())).doesNotExist();
        }
    }

    @Test
    void decodesWebpWithRuntimeProvider() {
        byte[] bytes = Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBIAAAAvAAAAAAfQ//73v/+BiOh/AAA=");
        var files = new ProductImageFiles(root.toString());
        assertThat(files.inspect(new MockMultipartFile("file", "small.webp", null, bytes)).contentType())
                .isEqualTo("image/webp");
        assertCode(() -> files.inspect(mock(Arrays.copyOf(bytes, bytes.length - 1))), ErrorCode.INVALID_IMAGE);
    }

    @Test
    void rejectsUnsupportedCorruptOversizedAndOverDimensionFiles() throws Exception {
        var files = new ProductImageFiles(root.toString());
        assertCode(() -> files.inspect(mock("not a picture".getBytes(java.nio.charset.StandardCharsets.US_ASCII))),
                ErrorCode.UNSUPPORTED_MEDIA_TYPE);
        assertCode(() -> files.inspect(mock(new byte[]{(byte) 0xff, (byte) 0xd8, 42})), ErrorCode.INVALID_IMAGE);
        assertCode(() -> files.inspect(mock(new byte[ProductImageFiles.MAX_BYTES + 1])), ErrorCode.FILE_TOO_LARGE);
        byte[] wide = encode("png", 10_001);
        assertCode(() -> files.inspect(mock(wide)), ErrorCode.INVALID_IMAGE);
        byte[] png = encode("png", 2);
        assertCode(() -> files.inspect(mock(Arrays.copyOf(png, png.length - 12))), ErrorCode.INVALID_IMAGE);
    }

    @Test
    void rejectsTraversalAndUnavailableRootWithoutWritingElsewhere() throws Exception {
        var files = new ProductImageFiles(root.toString());
        assertCode(() -> files.read(new StoredFile("../secret", "test.png", "image/png", 1)),
                ErrorCode.SERVICE_UNAVAILABLE);
        var checked = files.inspect(mock(encode("png", 2)));
        assertCode(() -> new ProductImageFiles("").save(checked), ErrorCode.SERVICE_UNAVAILABLE);
        try (var entries = Files.list(root)) {
            assertThat(entries.count()).isZero();
        }
    }

    @Test
    void acceptsAbsoluteRootWrittenWithForwardSlashesAndTrailingSeparator() throws Exception {
        var files = new ProductImageFiles(root.toString().replace('\\', '/') + "/");
        StoredFile file = files.save(files.inspect(mock(encode("png", 2))));
        assertThat(root.resolve(file.storageKey())).isRegularFile();
    }

    @Test
    void rejectsRelativeMissingAndNonDirectoryRootsWithoutCreatingThem() throws Exception {
        var checked = new ProductImageFiles(root.toString()).inspect(mock(encode("png", 2)));
        Path missing = root.resolve("missing");
        Path regularFile = Files.writeString(root.resolve("not-a-directory"), "x");
        for (String configured : new String[]{"relative-product-images", "./uploads", missing.toString(),
                regularFile.toString(), "   "}) {
            var files = new ProductImageFiles(configured);
            assertCode(() -> files.save(checked), ErrorCode.SERVICE_UNAVAILABLE);
            assertCode(() -> files.read(new StoredFile("00000000-0000-0000-0000-000000000000", "a.png", "image/png", 1)),
                    ErrorCode.SERVICE_UNAVAILABLE);
        }
        assertThat(missing).doesNotExist();
        assertThat(Path.of("relative-product-images")).doesNotExist();
        assertCode(() -> new ProductImageFiles(missing.toString()).expiredKeys(java.time.Instant.now()),
                ErrorCode.SERVICE_UNAVAILABLE);
        assertThat(new ProductImageFiles("").expiredKeys(java.time.Instant.now())).isEmpty();
        try (var entries = Files.list(root)) {
            assertThat(entries.toList()).containsExactly(regularFile);
        }
    }

    @Test
    void rejectsRootReachedThroughSymbolicLink() throws Exception {
        Path target = Files.createDirectory(root.resolve("target"));
        Path link = root.resolve("link");
        try {
            Files.createSymbolicLink(link, target);
        } catch (java.io.IOException | UnsupportedOperationException exception) {
            org.junit.jupiter.api.Assumptions.abort("Symbolic links are not available: " + exception);
        }
        var files = new ProductImageFiles(link.toString());
        var checked = files.inspect(mock(encode("png", 2)));
        assertCode(() -> files.save(checked), ErrorCode.SERVICE_UNAVAILABLE);
        try (var entries = Files.list(target)) {
            assertThat(entries.count()).isZero();
        }
    }

    private static MockMultipartFile mock(byte[] bytes) {
        return new MockMultipartFile("file", "photo.png", "image/png", bytes);
    }

    private static byte[] encode(String format, int width) throws Exception {
        var output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(width, 1, BufferedImage.TYPE_INT_RGB), format, output)).isTrue();
        return output.toByteArray();
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }
}
