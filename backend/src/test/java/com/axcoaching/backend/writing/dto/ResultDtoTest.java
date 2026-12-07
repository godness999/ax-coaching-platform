package com.axcoaching.backend.writing.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.DocumentType;
import com.axcoaching.backend.writing.entity.ResultSource;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D-RS-01 query parsing/boundaries and ResultVersion serialization (API 6.9, 7.1, 7.3). No Spring context
 * or database; uses the shared strict JSON customizer. Which versions are listed, their order and
 * re-reads are repository/service checks.
 */
class ResultDtoTest {
    private static final Instant CONFIRMED = Instant.parse("2026-11-24T05:20:00.123456789Z");
    private final JsonMapper mapper;

    ResultDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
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

    private static ContentRevision version(ResultSource source, int no, String title, String body, long id) {
        ContentDocument document = ContentDocument.forResult(instance(CreatorProfile.class), source, CONFIRMED);
        ReflectionTestUtils.setField(document, "contentDocumentId", 40L);
        ContentRevision revision = ContentRevision.composed(document, no, title, body, "result-v1", CONFIRMED);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    private static Map<String, String[]> params(String... pairs) {
        var map = new java.util.LinkedHashMap<String, String[]>();
        for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], new String[] {pairs[i + 1]});
        return map;
    }

    private static ErrorCode code(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            return e.code();
        }
        throw new AssertionError("no ApiException");
    }

    // --- ResultVersion ---------------------------------------------------------------------------------

    @Test void resultVersionSerializesEveryFieldWithStringIdsIntegerVersionAndExactText() {
        String body = "브랜드의 약속 (미션·비전·가치)\n  문장 끝 공백  \n\n브랜드의 성격 (에센스·퍼스널리티)\n문장";
        JsonNode node = json(ResultVersionResponse.from(version(ResultSource.BRAND_DOCUMENT, 2, " 나의 공방 브랜드 문서", body, 88L)));
        Set<String> names = new HashSet<>();
        node.propertyNames().forEach(names::add);
        assertThat(names).containsExactlyInAnyOrder("resultId", "documentId", "resultSource", "documentType", "title",
                "version", "body", "confirmedAt", "sourceType", "productId", "workProjectId", "latestConfirmed");
        assertThat(node.get("resultId").isString()).isTrue();
        assertThat(node.get("resultId").asString()).isEqualTo("88");
        assertThat(node.get("documentId").asString()).isEqualTo("40");
        assertThat(node.get("resultSource").asString()).isEqualTo("BRAND_DOCUMENT");
        assertThat(node.get("documentType").asString()).isEqualTo("BRAND_DOCUMENT");
        assertThat(node.get("version").isInt()).as("revisionNo is a JSON integer").isTrue();
        assertThat(node.get("version").asInt()).isEqualTo(2);
        assertThat(node.get("title").asString()).isEqualTo(" 나의 공방 브랜드 문서");
        assertThat(node.get("body").asString()).as("whitespace and line breaks kept").isEqualTo(body);
        assertThat(node.get("confirmedAt").asString()).isEqualTo("2026-11-24T05:20:00.123456Z");
        assertThat(node.get("sourceType").asString()).isEqualTo("COMPOSED");
        assertThat(node.get("productId").isNull()).as("onboarding results have no product").isTrue();
        assertThat(node.get("workProjectId").isNull()).isTrue();
    }

    @Test void sourceIdentifiesAndTypeOnlyCategorizes() {
        assertThat(json(ResultVersionResponse.from(version(ResultSource.BRAND_FIRST_DOCUMENT, 1, "t", "b", 1L)))
                .get("documentType").asString()).isEqualTo("BRAND_DOCUMENT");
        assertThat(json(ResultVersionResponse.from(version(ResultSource.DESIGN_SYSTEM, 1, "t", "b", 2L)))
                .get("documentType").asString()).isEqualTo("DESIGN_ASSET");
        JsonNode stage = json(ResultVersionResponse.from(version(ResultSource.CHECKPOINT_PRODUCTS, 1, "t", "", 3L)));
        assertThat(stage.get("documentType").asString()).isEqualTo("STAGE_SUMMARY");
        assertThat(stage.get("body").asString()).isEmpty();
    }

    @Test void nonResultOrUnconfirmedVersionsFailLoudly() {
        ContentRevision unconfirmed = version(ResultSource.CHECKPOINT_ABOUT, 1, "t", "b", 5L);
        ReflectionTestUtils.setField(unconfirmed, "confirmedAt", null);
        assertThatIllegalStateException().isThrownBy(() -> ResultVersionResponse.from(unconfirmed));
        ContentRevision productText = version(ResultSource.CHECKPOINT_ABOUT, 1, "t", "b", 6L);
        ReflectionTestUtils.setField(productText.getContentDocument(), "resultSource", null);
        assertThatIllegalStateException().isThrownBy(() -> ResultVersionResponse.from(productText));
    }

    @Test void confirmedProductDescriptionIsAResultWithoutSourceButWithProductAndWorkIds() {
        ContentDocument document = ContentDocument.forResult(instance(CreatorProfile.class), ResultSource.BRAND_DOCUMENT, CONFIRMED);
        ContentRevision revision = ContentRevision.composed(document, 2, "소개글", "본문\n둘째 줄 ", "x", CONFIRMED);
        ReflectionTestUtils.setField(document, "resultSource", null);
        ReflectionTestUtils.setField(document, "documentType", DocumentType.PRODUCT_DESCRIPTION);
        ReflectionTestUtils.setField(document, "contentDocumentId", 41L);
        var product = instance(com.axcoaching.backend.product.entity.Product.class);
        ReflectionTestUtils.setField(product, "productId", 7L);
        var work = instance(com.axcoaching.backend.work.entity.WorkProject.class);
        ReflectionTestUtils.setField(work, "workProjectId", 9L);
        ReflectionTestUtils.setField(document, "product", product);
        ReflectionTestUtils.setField(document, "workProject", work);
        ReflectionTestUtils.setField(revision, "contentRevisionId", 99L);
        ReflectionTestUtils.setField(revision, "sourceType", com.axcoaching.backend.writing.entity.RevisionSourceType.REVIEW_APPLIED);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 99L);
        JsonNode node = json(ResultVersionResponse.from(revision));
        assertThat(node.get("resultSource").isNull()).as("no fake source for product descriptions").isTrue();
        assertThat(node.get("documentType").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        assertThat(node.get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(node.get("productId").asString()).isEqualTo("7");
        assertThat(node.get("workProjectId").asString()).isEqualTo("9");
        assertThat(node.get("latestConfirmed").asBoolean()).isTrue();
        assertThat(node.get("body").asString()).isEqualTo("본문\n둘째 줄 ");
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 100L);
        assertThat(json(ResultVersionResponse.from(revision)).get("latestConfirmed").asBoolean()).isFalse();
    }

    @Test void resultPageUsesTheCommonPageShape() {
        var page = new PageImpl<>(List.of(version(ResultSource.CHECKPOINT_ABOUT, 1, "작가님 소개 정리 문서", "b", 7L)),
                PageRequest.of(1, 1), 3);
        JsonNode node = json(ApiSuccess.of(PageResponse.from(page, ResultVersionResponse::from))).get("data");
        assertThat(node.get("items").get(0).get("resultId").asString()).isEqualTo("7");
        assertThat(node.get("page").asInt()).isEqualTo(1);
        assertThat(node.get("size").asInt()).isEqualTo(1);
        assertThat(node.get("totalElements").asString()).isEqualTo("3");
        assertThat(node.get("totalPages").asInt()).isEqualTo(3);
        assertThat(node.get("hasNext").asBoolean()).isTrue();
    }

    // --- D-RS-01 query ---------------------------------------------------------------------------------

    @Test void queryDefaultsAndFilters() {
        assertThat(ResultListQuery.parse(Map.of())).isEqualTo(new ResultListQuery(0, 100, null, null));
        assertThat(ResultListQuery.parse(params("page", "2", "size", "1", "documentType", "STAGE_SUMMARY",
                "resultSource", "CHECKPOINT_DESIGN")))
                .isEqualTo(new ResultListQuery(2, 1, DocumentType.STAGE_SUMMARY, ResultSource.CHECKPOINT_DESIGN));
        assertThat(ResultListQuery.parse(params("documentType", "DESIGN_ASSET", "resultSource", "BRAND_DOCUMENT")))
                .as("mismatching filters are a valid query (empty result)")
                .isEqualTo(new ResultListQuery(0, 100, DocumentType.DESIGN_ASSET, ResultSource.BRAND_DOCUMENT));
        for (ResultSource source : ResultSource.values()) {
            assertThat(ResultListQuery.parse(params("resultSource", source.name())).resultSource()).isEqualTo(source);
        }
        assertThat(ResultListQuery.parse(params("size", "100")).pageable().getPageSize()).isEqualTo(100);
        assertThat(ResultListQuery.parse(Map.of()).pageable().getSort().isSorted()).isFalse();
    }

    @Test void invalidCodesAndUnexpectedParametersAre400() {
        for (String type : List.of("FUNDING_STORY", "brand_document", " BRAND_DOCUMENT", "", "ALL")) {
            assertThat(code(() -> ResultListQuery.parse(params("documentType", type)))).as(type)
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        for (String source : List.of("brand-document", "BRAND_DOCUMENT ", "", "CHECKPOINT")) {
            assertThat(code(() -> ResultListQuery.parse(params("resultSource", source)))).as(source)
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThat(code(() -> ResultListQuery.parse(params("sort", "confirmedAt")))).isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> ResultListQuery.parse(params("type", "STAGE_SUMMARY")))).isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> ResultListQuery.parse(Map.of("resultSource",
                new String[] {"BRAND_DOCUMENT", "DESIGN_SYSTEM"})))).as("repeated").isEqualTo(ErrorCode.INVALID_REQUEST);
        for (String value : List.of("01", "+1", "1.0", "", "a")) {
            assertThat(code(() -> ResultListQuery.parse(params("page", value)))).as(value).isEqualTo(ErrorCode.INVALID_REQUEST);
        }
    }

    @Test void pageBoundariesAre422WithEveryField() {
        assertThat(ResultListQuery.parse(params("page", "2147483647", "size", "1")).page()).isEqualTo(Integer.MAX_VALUE);
        assertThatThrownBy(() -> ResultListQuery.parse(params("page", "-1", "size", "101")))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(e.fieldErrors()).extracting(f -> f.field()).containsExactly("page", "size");
                });
        assertThat(code(() -> ResultListQuery.parse(params("size", "0")))).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(code(() -> ResultListQuery.parse(params("page", "2147483648")))).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(code(() -> ResultListQuery.parse(params("page", "99999999999999999999")))).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(code(() -> ResultListQuery.parse(params("documentType", "NOPE", "size", "0"))))
                .as("code 400 is decided before range 422").isEqualTo(ErrorCode.INVALID_REQUEST);
    }
}
