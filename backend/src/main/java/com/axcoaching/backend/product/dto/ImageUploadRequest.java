package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.product.entity.ProductImage.CutCode;
import org.springframework.web.multipart.MultipartFile;

/** D-IM-02 multipart parts. The idempotency key is supplied separately as an HTTP header. */
public record ImageUploadRequest(MultipartFile file, String expectedProductVersion, String cutCode) {
    public Command toCommand() {
        if (file == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        long version = ImageVersionRequest.requireVersion(expectedProductVersion, "expectedProductVersion");
        return new Command(file, version, parseCutCode());
    }

    private CutCode parseCutCode() {
        if (cutCode == null) {
            return null;
        }
        if ("null".equals(cutCode)) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        try {
            return CutCode.valueOf(cutCode);
        } catch (IllegalArgumentException exception) {
            throw ImageVersionRequest.invalidField("cutCode", "허용된 사진 컷 코드를 입력해 주세요.");
        }
    }

    public record Command(MultipartFile file, long expectedProductVersion, CutCode cutCode) {}
}
