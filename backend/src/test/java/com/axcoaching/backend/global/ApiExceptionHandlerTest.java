package com.axcoaching.backend.global;

import com.axcoaching.backend.global.error.*;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ApiExceptionHandlerTest {
    private MockMvc mvc;
    @BeforeEach void setup() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new FixtureController())
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build())).build();
    }
    @RestController static class FixtureController {
        record Input(@Size(max = 3) String name) {}
        @PatchMapping("/fixture") Input patch(@Valid @RequestBody Input input) { return input; }
        @GetMapping("/fixture/{code}") void fail(@PathVariable String code) {
            switch (code) {
                case "conflict" -> throw new ApiException(ErrorCode.VERSION_CONFLICT, List.of(),
                        Map.of("currentVersion", "9223372036854775807"));
                case "initial" -> throw new ApiException(ErrorCode.INITIALIZATION_REQUIRED);
                case "empty" -> throw new ApiException(ErrorCode.EMPTY_PATCH);
                case "database" -> throw new DataAccessResourceFailureException("secret SQL password");
                default -> throw new IllegalStateException("secret SQL password");
            }
        }
    }
    @Test void malformedAndValidationHaveDifferentStatuses() throws Exception {
        for (String body : new String[]{"{", "{\"extra\":1}", "{\"name\":1}",
                "{\"name\":\"a\",\"name\":\"b\"}"}) {
            mvc.perform(patch("/fixture").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.error.fieldErrors").isEmpty())
                    .andExpect(jsonPath("$.error.details").isEmpty())
                    .andExpect(jsonPath("$.meta.requestId").isNotEmpty())
                    .andExpect(jsonPath("$.meta.replayed").value(false));
        }
        mvc.perform(patch("/fixture").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"long\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("name"));
    }
    @Test void mapsBusinessAndInfrastructureErrorsWithoutLeakingDetails() throws Exception {
        mvc.perform(get("/fixture/conflict")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.details.currentVersion").value("9223372036854775807"));
        mvc.perform(get("/fixture/initial")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INITIALIZATION_REQUIRED"));
        mvc.perform(get("/fixture/empty")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/fixture/database")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
        mvc.perform(get("/fixture/unexpected")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
    }
}
