package com.axcoaching.backend.product.service;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.product.entity.Product;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

final class ProductCreationHash {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ProductCreationHash() {}

    static String of(Product.Content content) {
        Map<String, String> body = new TreeMap<>();
        body.put("name", content.name());
        body.put("material", content.material());
        body.put("price", DecimalStrings.money(content.price()));
        body.put("sizeDescription", content.sizeDescription());
        body.put("productionMethod", content.productionMethod());
        body.put("description", content.description());

        return canonical("/api/products", body);
    }

    static String canonical(String path, Map<String, ?> body) {
        Map<String, Object> request = new TreeMap<>();
        request.put("body", body);
        request.put("method", "POST");
        request.put("path", path);
        return sha256(JSON.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
