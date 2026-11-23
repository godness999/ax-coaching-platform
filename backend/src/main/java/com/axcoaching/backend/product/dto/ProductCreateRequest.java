package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.product.entity.Product;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** The six optional fields in API.md ProductCreate. */
public record ProductCreateRequest(
        String name, String material, String price, String sizeDescription,
        String productionMethod, String description) {

    private static final int TEXT_LIMIT = 5_000;
    private static final Pattern MONEY12 = Pattern.compile("0|[1-9][0-9]{0,11}");

    public Product.Content toContent() {
        List<ApiError.FieldError> errors = new ArrayList<>();
        String normalizedName = text(errors, "name", name, 200);
        String normalizedMaterial = text(errors, "material", material, 500);
        BigDecimal normalizedPrice = null;
        if (price != null) {
            if (MONEY12.matcher(price).matches()) {
                normalizedPrice = DecimalStrings.money(price);
            } else {
                errors.add(fieldError("price", "0~999999999999 사이의 정규 정수 문자열을 입력해 주세요."));
            }
        }
        String normalizedSize = text(errors, "sizeDescription", sizeDescription, 500);
        String normalizedMethod = text(errors, "productionMethod", productionMethod, TEXT_LIMIT);
        String normalizedDescription = text(errors, "description", description, TEXT_LIMIT);
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors, Map.of());
        }
        return new Product.Content(normalizedName, normalizedMaterial, normalizedPrice,
                normalizedSize, normalizedMethod, normalizedDescription);
    }

    private static String text(List<ApiError.FieldError> errors, String field, String input, int maxLength) {
        String value = BlankText.blankToNull(input);
        if (value == null) {
            return null;
        }
        // At most three UTF-8 bytes per UTF-16 unit: these limits also bound TEXT below 60,000 bytes.
        if (value.length() > maxLength) {
            errors.add(fieldError(field, maxLength + "자 이하로 입력해 주세요."));
        } else if (value.codePoints().anyMatch(code -> code >= Character.MIN_SURROGATE
                && code <= Character.MAX_SURROGATE)) {
            errors.add(fieldError(field, "올바르지 않은 문자가 포함되어 있어요."));
        }
        return value;
    }

    static ApiError.FieldError fieldError(String field, String message) {
        return new ApiError.FieldError(field, ErrorCode.VALIDATION_FAILED.name(), message);
    }
}
