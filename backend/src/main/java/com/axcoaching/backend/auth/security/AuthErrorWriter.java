package com.axcoaching.backend.auth.security;

import com.axcoaching.backend.global.error.ApiError;
import com.axcoaching.backend.global.error.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

final class AuthErrorWriter {
    private final JsonMapper mapper;

    AuthErrorWriter(JsonMapper mapper) { this.mapper = mapper; }

    void write(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
        mapper.writeValue(response.getOutputStream(), new ApiError(
                new ApiError.Error(code.name(), code.message, List.of(), Map.of()), ApiError.Meta.fresh()));
    }
}
