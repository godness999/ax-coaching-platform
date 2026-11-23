package com.axcoaching.backend.product.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import org.springframework.web.multipart.MultipartFile;

/** D-IM-04 multipart parts. Both versions are required. */
public record ImageReplaceRequest(MultipartFile file, String expectedVersion, String expectedProductVersion) {
    public Command toCommand() {
        if (file == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        return new Command(file, ImageVersionRequest.requireVersion(expectedVersion, "expectedVersion"),
                ImageVersionRequest.requireVersion(expectedProductVersion, "expectedProductVersion"));
    }

    public record Command(MultipartFile file, long expectedVersion, long expectedProductVersion) {}
}
