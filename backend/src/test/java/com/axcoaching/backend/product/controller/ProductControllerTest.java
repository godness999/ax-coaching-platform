package com.axcoaching.backend.product.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ApiExceptionHandler;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.web.RequestBodyLimitFilter;
import com.axcoaching.backend.product.dto.ProductCreateRequest;
import com.axcoaching.backend.product.dto.ProductPatchCommand;
import com.axcoaching.backend.product.dto.ProductResponse;
import com.axcoaching.backend.product.service.ProductService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import tools.jackson.databind.json.JsonMapper;

class ProductControllerTest {
    private static final String PATH = "/api/products";
    private static final String ID = "9007199254740993";
    private static final String KEY = "creation_key_0001";
    private static final String UPDATE = """
            {"expectedVersion":"0","name":null,"material":"  ","price":"999999999999"}""";

    private final ProductService service = mock(ProductService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mvc = MockMvcBuilders.standaloneSetup(new ProductController(service))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/").principal(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(new com.axcoaching.backend.auth.security.AuthPrincipal(1L, "fixture", 1L, "fixture-context"), null, java.util.List.of())))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(builder.build()))
                .addFilters(new RequestBodyLimitFilter()).build();
    }

    @Test
    void creationReturns201WithLocationAndReplayReturns200WithCurrentState() throws Exception {
        var request = new ProductCreateRequest(" 유기 그릇 ", null, "0", null, null, null);
        when(service.create(1L, KEY, request))
                .thenReturn(new ProductService.CreationResult(product(" 유기 그릇 ", "0", "0"), false),
                        new ProductService.CreationResult(product("수정된 이름", "0", "1"), true));
        String body = """
                {"name":" 유기 그릇 ","price":"0"}""";

        create(body).andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, PATH + "/" + ID))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.productId").isString())
                .andExpect(jsonPath("$.data.productId").value(ID))
                .andExpect(jsonPath("$.data.version").isString())
                .andExpect(jsonPath("$.data.version").value("0"))
                .andExpect(jsonPath("$.data.price").isString())
                .andExpect(jsonPath("$.data.price").value("0"))
                .andExpect(jsonPath("$.data.name").value(" 유기 그릇 "))
                .andExpect(jsonPath("$.data.images").isEmpty())
                .andExpect(content().string(containsString("\"primaryImageId\":null")))
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));

        create(body).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.name").value("수정된 이름"))
                .andExpect(jsonPath("$.data.version").value("1"))
                .andExpect(jsonPath("$.meta.replayed").value(true));
    }

    @Test
    void differentRequestWithTheSameKeyReturns409() throws Exception {
        when(service.create(org.mockito.ArgumentMatchers.eq(1L), eq(KEY), any())).thenThrow(new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED));
        error(create("{\"name\":\"다른 상품\"}"), 409, "IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void patchReturns200AndBindsStrictIdAndNormalizedChanges() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), eq(Long.parseLong(ID)), any())).thenReturn(product(null, "999999999999", "1"));
        update(UPDATE).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value("1"))
                .andExpect(jsonPath("$.data.price").value("999999999999"))
                .andExpect(jsonPath("$.meta.replayed").value(false));

        var captor = ArgumentCaptor.forClass(ProductPatchCommand.class);
        verify(service).update(org.mockito.ArgumentMatchers.eq(1L), eq(Long.parseLong(ID)), captor.capture());
        var command = captor.getValue();
        assertThat(command.expectedVersion()).isZero();
        assertThat(command.name().present()).isTrue();
        assertThat(command.name().value()).isNull();
        assertThat(command.material().present()).isTrue();
        assertThat(command.material().value()).isNull();
        assertThat(command.price().value()).isEqualByComparingTo("999999999999");
        assertThat(command.description().present()).isFalse();
    }

    @Test
    void versionConflictReturns409WithCurrentVersion() throws Exception {
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), eq(Long.parseLong(ID)), any())).thenThrow(new ApiException(
                ErrorCode.VERSION_CONFLICT, List.of(),
                Map.of("resourceType", "PRODUCT", "resourceId", ID, "currentVersion", "3")));
        error(update(UPDATE), 409, "VERSION_CONFLICT")
                .andExpect(jsonPath("$.error.details.resourceType").value("PRODUCT"))
                .andExpect(jsonPath("$.error.details.resourceId").value(ID))
                .andExpect(jsonPath("$.error.details.currentVersion").isString())
                .andExpect(jsonPath("$.error.details.currentVersion").value("3"));
    }

    @Test
    void missingKeyAndInvalidPathIdsAreRejectedBeforeService() throws Exception {
        error(mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "INVALID_REQUEST");
        for (String id : List.of("0", "01", "-1", "1e3", "9223372036854775808")) {
            error(mvc.perform(patch(PATH + "/" + id).contentType(MediaType.APPLICATION_JSON).content(UPDATE)),
                    400, "INVALID_REQUEST");
        }
        verifyNoInteractions(service);
    }

    @Test
    void strictJsonRejectsReadOnlyUnknownDuplicateAndWrongTypes() throws Exception {
        for (String body : List.of("{\"productId\":\"1\"}", "{\"features\":\"x\"}",
                "{\"unknown\":null}", "{\"name\":null,\"name\":\"a\"}", "{\"price\":0}")) {
            error(create(body), 400, "INVALID_REQUEST");
        }
        for (String body : List.of("{\"expectedVersion\":0,\"name\":null}",
                "{\"expectedVersion\":\"01\",\"name\":null}", "{\"expectedVersion\":\"0\",\"version\":\"0\"}",
                "{\"expectedVersion\":\"0\",\"price\":null,\"price\":\"1\"}")) {
            error(update(body), 400, "INVALID_REQUEST");
        }
        verifyNoInteractions(service);
    }

    @Test
    void emptyPatchAndOutOfRangeValuesUse422() throws Exception {
        error(update("{\"expectedVersion\":\"0\"}"), 422, "EMPTY_PATCH");
        error(update("{\"name\":null}"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("expectedVersion"));
        error(update("{\"expectedVersion\":\"0\",\"price\":\"1000000000000\"}"), 422, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.fieldErrors[0].field").value("price"));
        verifyNoInteractions(service);
    }

    @Test
    void serviceFailuresKeepTheirErrorStatus() throws Exception {
        when(service.create(org.mockito.ArgumentMatchers.eq(1L), eq("short"), any())).thenThrow(new ApiException(ErrorCode.INVALID_REQUEST));
        error(mvc.perform(post(PATH).header("Idempotency-Key", "short").contentType(MediaType.APPLICATION_JSON)
                .content("{}")), 400, "INVALID_REQUEST");
        when(service.create(org.mockito.ArgumentMatchers.eq(1L), eq(KEY), any())).thenThrow(new ApiException(ErrorCode.INITIALIZATION_REQUIRED));
        error(create("{}"), 503, "INITIALIZATION_REQUIRED");
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), eq(Long.parseLong(ID)), any()))
                .thenThrow(new ApiException(ErrorCode.RESOURCE_NOT_FOUND))
                .thenThrow(new ApiException(ErrorCode.RESOURCE_ARCHIVED))
                .thenThrow(new CannotAcquireLockException("lock timeout"));
        error(update(UPDATE), 404, "RESOURCE_NOT_FOUND");
        error(update(UPDATE), 409, "RESOURCE_ARCHIVED");
        error(update(UPDATE), 503, "SERVICE_UNAVAILABLE");
    }

    @Test
    void commitFailureNeverReturnsSuccessOrLocation() throws Exception {
        var failure = new TransactionSystemException("internal commit failure");
        when(service.create(org.mockito.ArgumentMatchers.eq(1L), eq(KEY), any())).thenThrow(failure);
        when(service.update(org.mockito.ArgumentMatchers.eq(1L), eq(Long.parseLong(ID)), any())).thenThrow(failure);

        error(create("{}"), 500, "INTERNAL_ERROR")
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().string(not(containsString("internal commit failure"))));
        error(update(UPDATE), 500, "INTERNAL_ERROR");
    }

    @Test
    void routesMediaAndBodyLimitsUseTheSharedContract() throws Exception {
        error(mvc.perform(get(PATH + "/" + ID)), 404, "RESOURCE_NOT_FOUND");
        error(mvc.perform(post(PATH).contentType(MediaType.TEXT_PLAIN).content("{}")),
                415, "UNSUPPORTED_MEDIA_TYPE");
        error(mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_PLAIN)
                .content("{}")), 400, "INVALID_REQUEST");
        error(create("{}" + " ".repeat((int) RequestBodyLimitFilter.MAX_BODY_BYTES)), 413, "REQUEST_TOO_LARGE");
        verifyNoInteractions(service);
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post(PATH).header("Idempotency-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions update(String body) throws Exception {
        return mvc.perform(patch(PATH + "/" + ID).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static ResultActions error(ResultActions result, int statusCode, String code) throws Exception {
        return result.andExpect(status().is(statusCode))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.meta.requestId").value(startsWith("req_")))
                .andExpect(jsonPath("$.meta.replayed").value(false));
    }

    private static ProductResponse product(String name, String price, String version) {
        return new ProductResponse(ID, name, null, null, price, null, null, null, null,
                "UNCONFIRMED", null, null, false, null, List.of(), version,
                "2026-11-23T00:00:00.000000Z", "2026-11-23T00:00:00.000000Z");
    }
}
