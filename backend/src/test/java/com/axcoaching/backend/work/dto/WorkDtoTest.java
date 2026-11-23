package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/** DB-free: JSON binding, stateless rules, hash body and response shape. Row/version/product rules are the service's. */
class WorkDtoTest {
    private static final WorkProject.Draft CURRENT = new WorkProject.Draft("이름", 12L, "이야기", "구성", 1);
    private final JsonMapper mapper;

    WorkDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    // ---- D-WK-02 WorkCreate -------------------------------------------------------------------------

    private WorkCreateCommand create(String json) {
        return mapper.readValue(json, WorkCreateRequest.class).toCommand();
    }

    @Test void createKeepsTypeProductAndTitle() {
        assertThat(create("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"12\",\"title\":\" 유기 그릇 상세페이지 \"}"))
                .isEqualTo(new WorkCreateCommand(WorkProject.WorkType.DETAIL_PAGE, 12L, " 유기 그릇 상세페이지 "));
        for (WorkProject.WorkType type : WorkProject.WorkType.values()) {
            assertThat(create("{\"workType\":\"" + type.name() + "\"}").workType()).isEqualTo(type);
        }
    }

    @Test void createOmittedNullAndBlankAreNull() {
        var omitted = create("{\"workType\":\"PRINT\"}");
        assertThat(omitted.productId()).isNull();
        assertThat(omitted.title()).isNull();
        assertThat(create("{\"workType\":\"PRINT\",\"productId\":null,\"title\":null}")).isEqualTo(omitted);
        assertThat(create("{\"workType\":\"PRINT\",\"title\":\"\"}").title()).isNull();
        assertThat(create("{\"workType\":\"PRINT\",\"title\":\" \\t\\n\\u00a0\\ufeff\\u3000\"}").title()).isNull();
        assertThat(create("{\"workType\":\"PRINT\",\"title\":\"\\u200b\"}").title()).as("zero-width is content")
                .isEqualTo("\u200b");
    }

    @Test void createRejectsMissingOrUnknownTypeWith422() {
        assertFieldErrors(() -> create("{}"), "workType");
        assertFieldErrors(() -> create("{\"workType\":null}"), "workType");
        assertFieldErrors(() -> create("{\"workType\":\"POSTER\"}"), "workType");
        assertFieldErrors(() -> create("{\"workType\":\"detail_page\"}"), "workType");
        assertFieldErrors(() -> create("{\"workType\":\"\"}"), "workType");
        assertFieldErrors(() -> create("{\"title\":\"" + "가".repeat(201) + "\"}"), "workType", "title");
    }

    @Test void createTitleLimitIsInUtf16UnitsAfterNormalization() {
        assertThat(create("{\"workType\":\"PRINT\",\"title\":\"" + "가".repeat(200) + "\"}").title()).hasSize(200);
        assertFieldErrors(() -> create("{\"workType\":\"PRINT\",\"title\":\"" + "가".repeat(201) + "\"}"), "title");
        String emoji = "\uD83C\uDFFA"; // one code point, two UTF-16 units
        assertThat(create("{\"workType\":\"PRINT\",\"title\":\"" + emoji.repeat(100) + "\"}").title()).hasSize(200);
        assertFieldErrors(() -> create("{\"workType\":\"PRINT\",\"title\":\"" + emoji.repeat(100) + "a\"}"), "title");
        assertFieldErrors(() -> create("{\"workType\":\"PRINT\",\"title\":\"\\ud83c\"}"), "title");
    }

    @Test void createRejectsMalformedProductIdWith400() {
        for (String id : List.of("\"0\"", "\"012\"", "\"-1\"", "\"1.0\"", "\"abc\"", "\"\"", "\"9223372036854775808\"")) {
            assertThat(code(() -> create("{\"workType\":\"PRINT\",\"productId\":" + id + "}"))).as(id)
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThat(create("{\"workType\":\"PRINT\",\"productId\":\"9223372036854775807\"}").productId())
                .isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> create("{\"workType\":\"PRINT\",\"productId\":12}")).as("number, not string")
                .isInstanceOf(JacksonException.class);
    }

    @Test void createRejectsUnknownReadOnlyAndDuplicateKeys() {
        for (String field : List.of("status", "step", "context", "concept", "version", "workProjectId",
                "createdAt", "productAvailable")) {
            assertThatThrownBy(() -> create("{\"workType\":\"PRINT\",\"" + field + "\":null}")).as(field)
                    .isInstanceOf(JacksonException.class);
        }
        assertThatThrownBy(() -> create("{\"workType\":\"PRINT\",\"workType\":\"SNS_IMAGE\"}"))
                .isInstanceOf(JacksonException.class);
    }

    @Test void requestHashBodyMatchesApi36() {
        var body = create("{\"workType\":\"DETAIL_PAGE\",\"productId\":\"12\",\"title\":\"예시 상품 상세페이지\"}")
                .requestHashBody();
        assertThat(CanonicalJson.write(Map.of("method", "POST", "path", "/api/work-projects", "body", body)))
                .isEqualTo("{\"body\":{\"productId\":\"12\",\"title\":\"예시 상품 상세페이지\",\"workType\":\"DETAIL_PAGE\"},"
                        + "\"method\":\"POST\",\"path\":\"/api/work-projects\"}");
        String omitted = CanonicalJson.sha256Hex(create("{\"workType\":\"PRINT\"}").requestHashBody());
        assertThat(CanonicalJson.write(create("{\"workType\":\"PRINT\"}").requestHashBody()))
                .isEqualTo("{\"productId\":null,\"title\":null,\"workType\":\"PRINT\"}");
        assertThat(CanonicalJson.sha256Hex(create("{\"workType\":\"PRINT\",\"productId\":null,\"title\":\"  \"}")
                .requestHashBody())).as("omitted, null and blank hash alike").isEqualTo(omitted);
        assertThat(CanonicalJson.sha256Hex(create("{\"workType\":\"SNS_IMAGE\"}").requestHashBody())).isNotEqualTo(omitted);
        assertThat(CanonicalJson.sha256Hex(create("{\"workType\":\"PRINT\",\"title\":\" \u00a0x\"}").requestHashBody()))
                .as("non-blank text is not trimmed").isNotEqualTo(
                        CanonicalJson.sha256Hex(create("{\"workType\":\"PRINT\",\"title\":\"x\"}").requestHashBody()));
    }

    // ---- D-WK-04 WorkPatch --------------------------------------------------------------------------

    private WorkPatchCommand patch(String json) {
        return mapper.readValue(json, WorkPatchRequest.class).toCommand();
    }

    @Test void patchOmittedKeepsNullClearsValueReplaces() {
        assertThat(patch("{\"expectedVersion\":\"3\",\"title\":\"새 이름\"}").mergeInto(CURRENT))
                .isEqualTo(new WorkProject.Draft("새 이름", 12L, "이야기", "구성", 1));
        assertThat(patch("{\"expectedVersion\":\"3\",\"title\":null,\"productId\":null,\"context\":null,\"concept\":null}")
                .mergeInto(CURRENT)).isEqualTo(new WorkProject.Draft(null, null, null, null, 1));
        assertThat(patch("{\"expectedVersion\":\"3\",\"productId\":\"13\",\"step\":0}").mergeInto(CURRENT))
                .isEqualTo(new WorkProject.Draft("이름", 13L, "이야기", "구성", 0));
        var command = patch("{\"expectedVersion\":\"9223372036854775807\",\"step\":3}");
        assertThat(command.expectedVersion()).isEqualTo(Long.MAX_VALUE);
        assertThat(patch("{\"expectedVersion\":\"0\",\"step\":2}").expectedVersion()).isZero();
    }

    @Test void patchBlankAndEmptyTextBecomeNullOtherTextIsKept() {
        assertThat(patch("{\"expectedVersion\":\"1\",\"title\":\"\",\"context\":\"  \",\"concept\":\"\\n\"}")
                .mergeInto(CURRENT)).isEqualTo(new WorkProject.Draft(null, 12L, null, null, 1));
        assertThat(patch("{\"expectedVersion\":\"1\",\"context\":\" 줄\\n바꿈 \"}").mergeInto(CURRENT).context())
                .isEqualTo(" 줄\n바꿈 ");
    }

    @Test void patchNeedsExpectedVersionAndOneChange() {
        assertFieldErrors(() -> patch("{\"title\":\"x\"}"), "expectedVersion");
        assertFieldErrors(() -> patch("{\"expectedVersion\":null,\"title\":\"x\"}"), "expectedVersion");
        assertThat(code(() -> patch("{\"expectedVersion\":\"2\"}"))).isEqualTo(ErrorCode.EMPTY_PATCH);
        for (String version : List.of("\"-1\"", "\"01\"", "\"1.0\"", "\"\"", "\"9223372036854775808\"")) {
            assertThat(code(() -> patch("{\"expectedVersion\":" + version + ",\"step\":0}"))).as(version)
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThatThrownBy(() -> patch("{\"expectedVersion\":2,\"step\":0}")).isInstanceOf(JacksonException.class);
    }

    @Test void patchStepIsAJsonIntegerFromZeroToThree() {
        for (int step = 0; step <= 3; step++) {
            assertThat(patch("{\"expectedVersion\":\"1\",\"step\":" + step + "}").step().value()).isEqualTo(step);
        }
        assertFieldErrors(() -> patch("{\"expectedVersion\":\"1\",\"step\":4}"), "step");
        assertFieldErrors(() -> patch("{\"expectedVersion\":\"1\",\"step\":7}"), "step");
        assertFieldErrors(() -> patch("{\"expectedVersion\":\"1\",\"step\":-1}"), "step");
        assertFieldErrors(() -> patch("{\"expectedVersion\":\"1\",\"step\":null}"), "step");
        for (String step : List.of("\"3\"", "3.0", "true", "\"\"", "99999999999")) {
            assertThatThrownBy(() -> patch("{\"expectedVersion\":\"1\",\"step\":" + step + "}")).as(step)
                    .isInstanceOf(JacksonException.class);
        }
    }

    @Test void patchFieldLimitsAndProductIdFormat() {
        assertThat(patch("{\"expectedVersion\":\"1\",\"context\":\"" + "가".repeat(5_000) + "\"}").context().value())
                .hasSize(5_000);
        assertFieldErrors(() -> patch("{\"expectedVersion\":\"1\",\"title\":\"" + "가".repeat(201) + "\",\"context\":\""
                + "가".repeat(5_001) + "\",\"concept\":\"" + "가".repeat(5_001) + "\",\"step\":9}"),
                "title", "context", "concept", "step");
        assertFieldErrors(() -> patch("{\"expectedVersion\":\"1\",\"concept\":\"\\udc00\"}"), "concept");
        assertThat(code(() -> patch("{\"expectedVersion\":\"1\",\"productId\":\"0\"}"))).isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThatThrownBy(() -> patch("{\"expectedVersion\":\"1\",\"productId\":13}")).isInstanceOf(JacksonException.class);
    }

    @Test void patchRejectsReadOnlyUnknownAndDuplicateKeys() {
        for (String field : List.of("workType", "status", "version", "workProjectId", "createdAt", "updatedAt",
                "productAvailable", "creationIdempotencyKey")) {
            assertThatThrownBy(() -> patch("{\"expectedVersion\":\"1\",\"step\":0,\"" + field + "\":null}")).as(field)
                    .isInstanceOf(JacksonException.class);
        }
        assertThatThrownBy(() -> patch("{\"expectedVersion\":\"1\",\"step\":0,\"step\":1}"))
                .isInstanceOf(JacksonException.class);
    }

    // ---- Responses and list query -------------------------------------------------------------------

    @Test void responseWritesEveryFieldWithStringIdsAndIntegerStep() {
        var withProduct = work(31L, product(12L, null), 4L);
        withProduct.changeDraft("이름", withProduct.getProduct(), "이야기", null, 2, Instant.parse("2026-11-23T02:00:00Z"));
        assertThat(mapper.writeValueAsString(WorkProjectResponse.from(withProduct))).isEqualTo("{"
                + "\"workProjectId\":\"31\",\"workType\":\"DETAIL_PAGE\",\"title\":\"이름\",\"productId\":\"12\","
                + "\"productAvailable\":true,\"context\":\"이야기\",\"concept\":null,\"status\":\"DRAFT\",\"step\":2,"
                + "\"version\":\"4\",\"createdAt\":\"2026-11-23T01:02:03.123456Z\","
                + "\"updatedAt\":\"2026-11-23T02:00:00.000000Z\"}");

        var none = WorkProjectResponse.from(work(32L, null, 0L));
        assertThat(none.productId()).isNull();
        assertThat(none.productAvailable()).isFalse();
        assertThat(none.title()).isEqualTo("작업");

        var archived = WorkProjectResponse.from(work(33L, product(13L, Instant.parse("2026-11-23T03:00:00Z")), 0L));
        assertThat(archived.productId()).as("reference kept").isEqualTo("13");
        assertThat(archived.productAvailable()).isFalse();
    }

    @Test void pageResponseShape() {
        var source = new PageImpl<>(List.of(work(40L, null, 0L), work(39L, null, 0L)), PageRequest.of(0, 2), 3);
        var page = PageResponse.from(source, WorkProjectResponse::from);
        assertThat(page.items()).extracting(WorkProjectResponse::workProjectId).containsExactly("40", "39");
        assertThat(mapper.writeValueAsString(new PageResponse<>(List.of(), 5, 100, "0", 0, false)))
                .isEqualTo("{\"items\":[],\"page\":5,\"size\":100,\"totalElements\":\"0\",\"totalPages\":0,\"hasNext\":false}");
        assertThat(page.totalElements()).isEqualTo("3");
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(page.hasNext()).isTrue();
    }

    @Test void listQueryDefaultsAndBounds() {
        assertThat(WorkListQuery.parse(Map.of())).isEqualTo(new WorkListQuery(0, 100));
        assertThat(WorkListQuery.parse(Map.of("page", new String[] {"3"}, "size", new String[] {"1"})))
                .isEqualTo(new WorkListQuery(3, 1));
        assertThat(WorkListQuery.parse(Map.of("size", new String[] {"100"})).pageable().getSort().isUnsorted()).isTrue();
        assertFieldErrors(() -> WorkListQuery.parse(Map.of("page", new String[] {"-1"})), "page");
        assertFieldErrors(() -> WorkListQuery.parse(Map.of("page", new String[] {"99999999999999999999999"})), "page");
        assertFieldErrors(() -> WorkListQuery.parse(Map.of("size", new String[] {"0"})), "size");
        assertFieldErrors(() -> WorkListQuery.parse(Map.of("size", new String[] {"101"})), "size");
        assertFieldErrors(() -> WorkListQuery.parse(Map.of("page", new String[] {"-1"}, "size", new String[] {"101"})),
                "page", "size");
    }

    @Test void listQueryRejectsMalformedUnknownAndRepeatedParametersWith400() {
        for (String value : List.of("", "abc", "01", "+1", "1.0", "-0", " 1")) {
            assertThat(code(() -> WorkListQuery.parse(Map.of("page", new String[] {value})))).as(value)
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThat(code(() -> WorkListQuery.parse(Map.of("sort", new String[] {"createdAt"}))))
                .isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> WorkListQuery.parse(Map.of("page", new String[] {"0", "1"}))))
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private static ErrorCode code(Runnable call) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return ((ApiException) thrown).code();
    }

    private static void assertFieldErrors(Runnable call, String... fields) {
        var thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        var error = (ApiException) thrown;
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly(fields);
        assertThat(error.fieldErrors()).allSatisfy(e -> assertThat(e.code()).isEqualTo("VALIDATION_FAILED"));
    }

    private static WorkProject work(long id, Product product, long version) {
        var work = new WorkProject(instance(CreatorProfile.class), WorkProject.WorkType.DETAIL_PAGE, product, "작업",
                "work-dto-key-000001", "a".repeat(64), Instant.parse("2026-11-23T01:02:03.123456789Z"));
        ReflectionTestUtils.setField(work, "workProjectId", id);
        ReflectionTestUtils.setField(work, "version", version);
        return work;
    }

    private static Product product(long id, Instant archivedAt) {
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", id);
        ReflectionTestUtils.setField(product, "archivedAt", archivedAt);
        return product;
    }

    private static <T> T instance(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
