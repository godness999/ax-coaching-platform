package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.PatchValue;
import com.fasterxml.jackson.annotation.JsonSetter;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** API.md ProductPatch. Jackson invokes setters for supplied fields, including explicit nulls. */
public class ProductPatchRequest {
    private String expectedVersion;
    private PatchValue<String> name = PatchValue.absent();
    private PatchValue<String> material = PatchValue.absent();
    private PatchValue<String> price = PatchValue.absent();
    private PatchValue<String> sizeDescription = PatchValue.absent();
    private PatchValue<String> productionMethod = PatchValue.absent();
    private PatchValue<String> description = PatchValue.absent();

    @JsonSetter("expectedVersion") public void setExpectedVersion(String value) { expectedVersion = value; }
    @JsonSetter("name") public void setName(String value) { name = PatchValue.supplied(value); }
    @JsonSetter("material") public void setMaterial(String value) { material = PatchValue.supplied(value); }
    @JsonSetter("price") public void setPrice(String value) { price = PatchValue.supplied(value); }
    @JsonSetter("sizeDescription") public void setSizeDescription(String value) { sizeDescription = PatchValue.supplied(value); }
    @JsonSetter("productionMethod") public void setProductionMethod(String value) { productionMethod = PatchValue.supplied(value); }
    @JsonSetter("description") public void setDescription(String value) { description = PatchValue.supplied(value); }

    public ProductPatchCommand toCommand() {
        if (expectedVersion == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    List.of(ProductCreateRequest.fieldError("expectedVersion", "필수 항목이에요.")), Map.of());
        }
        long version = DecimalStrings.version(expectedVersion);
        if (Stream.of(name, material, price, sizeDescription, productionMethod, description)
                .noneMatch(PatchValue::present)) {
            throw new ApiException(ErrorCode.EMPTY_PATCH);
        }
        var content = new ProductCreateRequest(name.value(), material.value(), price.value(),
                sizeDescription.value(), productionMethod.value(), description.value()).toContent();
        return new ProductPatchCommand(version,
                normalized(name, content.name()),
                normalized(material, content.material()),
                normalized(price, content.price()),
                normalized(sizeDescription, content.sizeDescription()),
                normalized(productionMethod, content.productionMethod()),
                normalized(description, content.description()));
    }

    private static <T> PatchValue<T> normalized(PatchValue<String> input, T value) {
        return input.present() ? PatchValue.supplied(value) : PatchValue.absent();
    }
}
