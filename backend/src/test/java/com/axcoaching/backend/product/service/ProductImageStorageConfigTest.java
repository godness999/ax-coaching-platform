package com.axcoaching.backend.product.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.ProductImage.StoredFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;

/**
 * PRODUCT_IMAGE_STORAGE_ROOT path (API 6.7): application.properties maps it to product.images.storage-root,
 * and the root .env is imported as {@code file:../.env[.properties]}, i.e. parsed by the .properties loader.
 * Uses a temporary .env only; the developer's real .env is never read.
 */
class ProductImageStorageConfigTest {
    private static final String KEY = "product.images.storage-root";
    @TempDir Path dir;

    @Test
    void unsetVariableResolvesToBlankWithoutFallbackDirectory() throws IOException {
        var environment = environment(null);
        assertThat(environment.getProperty(KEY)).isEmpty();
        var files = new ProductImageFiles(environment.getProperty(KEY));
        assertThatThrownBy(() -> files.read(new StoredFile("00000000-0000-0000-0000-000000000000", "a.png",
                "image/png", 1))).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    void dotEnvValueReachesStorageRootVerbatimForWindowsAndLinuxStyles() throws IOException {
        assertThat(environment("C:/ax-coaching-data/product-images").getProperty(KEY))
                .isEqualTo("C:/ax-coaching-data/product-images");
        assertThat(environment("C:\\\\ax-coaching-data\\\\product-images").getProperty(KEY))
                .isEqualTo("C:\\ax-coaching-data\\product-images");
        assertThat(environment("/var/lib/ax-coaching/product-images").getProperty(KEY))
                .isEqualTo("/var/lib/ax-coaching/product-images");
    }

    @Test
    void singleBackslashesAreConsumedByPropertiesParsingAndTheResultIsRejected() throws IOException {
        String parsed = environment("C:\\ax-coaching-data\\product-images").getProperty(KEY);
        assertThat(parsed).isEqualTo("C:ax-coaching-dataproduct-images");
        var files = new ProductImageFiles(parsed);
        assertThatThrownBy(() -> files.expiredKeys(java.time.Instant.now())).isInstanceOfSatisfying(
                ApiException.class, error -> assertThat(error.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    void configuredTemporaryDirectoryIsUsableAsStorageRoot() throws IOException {
        Path storage = Files.createDirectory(dir.resolve("product-images"));
        var files = new ProductImageFiles(environment(storage.toString().replace('\\', '/')).getProperty(KEY));
        assertThat(files.expiredKeys(java.time.Instant.now())).isEmpty();
    }

    /** application.properties plus a temporary .env holding only the given value (none when null). */
    private StandardEnvironment environment(String value) throws IOException {
        var loader = new PropertiesPropertySourceLoader();
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        Path dotEnv = Files.writeString(dir.resolve(".env"), "# MySQL\nDB_URL=\nDB_USERNAME=\nDB_PASSWORD=\n"
                + (value == null ? "" : "PRODUCT_IMAGE_STORAGE_ROOT=" + value + "\n"));
        loader.load("dotenv", new FileSystemResource(dotEnv)).forEach(environment.getPropertySources()::addLast);
        loader.load("application", new ClassPathResource("application.properties"))
                .forEach(environment.getPropertySources()::addLast);
        assertThat(environment.getPropertySources().get("application")).isNotNull();
        return environment;
    }
}
