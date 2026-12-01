package com.axcoaching.backend.writing.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.ResultSource;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-1-3: response DTOs of EP-WR-12, EP-WR-13 and EP-WR-03 (API B13.4, B13.7, B8.1). No Spring context or
 * database; uses the shared strict JSON customizer. These endpoints take no request body, so there is no
 * request DTO to test. The entity has no mutator for product description versions yet (W1-2), so the
 * documents and versions are set up through reflection, only in this test. Which rows the service reads and
 * the derived {@code sourceChanged} value are service concerns; here they are inputs.
 */
class ProductDescriptionDtoTest {
    private static final Instant CREATED = Instant.parse("2026-11-26T03:00:00.123456789Z");
    private static final Instant UPDATED = Instant.parse("2026-11-26T04:30:15.5Z");
    private static final Instant CONFIRMED = Instant.parse("2026-11-26T05:00:00Z");
    private static final long DOCUMENT = 41L;
    private static final long WORK = 31L;
    private static final long PRODUCT = 12L;

    private final JsonMapper mapper;

    ProductDescriptionDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static List<String> names(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }

    // ---- EP-WR-12 / EP-WR-03: DocumentDetail ----------------------------------------------------------

    @Test void emptyDocumentIsAnExistingDocumentWithNullPointersAndNullVersions() {
        ContentDocument document = document(DOCUMENT, 0L);

        JsonNode body = json(ApiSuccess.of(detail(document, null, null, null)));

        assertThat(names(body)).containsExactly("data", "meta");
        assertThat(body.get("meta").get("replayed").isBoolean()).isTrue();
        assertThat(body.get("meta").get("replayed").asBoolean()).isFalse();
        assertThat(body.get("meta").get("requestId").isString()).isTrue();
        JsonNode data = body.get("data");
        assertThat(names(data)).containsExactly("document", "currentRevision", "confirmedRevision");
        assertThat(data.get("currentRevision").isNull()).as("present as null, not omitted").isTrue();
        assertThat(data.get("confirmedRevision").isNull()).isTrue();

        JsonNode doc = data.get("document");
        assertThat(names(doc)).containsExactly("contentDocumentId", "productId", "workProjectId", "documentType",
                "fundingPlanId", "currentRevisionId", "confirmedRevisionId", "archivedAt", "state",
                "productMatchesWork", "version", "createdAt", "updatedAt");
        assertThat(doc.get("contentDocumentId").asString()).isEqualTo("41");
        assertThat(doc.get("productId").asString()).isEqualTo("12");
        assertThat(doc.get("workProjectId").asString()).isEqualTo("31");
        assertThat(doc.get("documentType").asString()).isEqualTo("PRODUCT_DESCRIPTION");
        for (String nullField : List.of("fundingPlanId", "currentRevisionId", "confirmedRevisionId", "archivedAt")) {
            assertThat(doc.get(nullField).isNull()).as(nullField).isTrue();
        }
        assertThat(doc.get("state").asString()).isEqualTo("EMPTY");
        assertThat(doc.get("productMatchesWork").isBoolean()).isTrue();
        assertThat(doc.get("productMatchesWork").asBoolean()).isTrue();
        assertThat(doc.get("version").isString()).as("version is a decimal string").isTrue();
        assertThat(doc.get("version").asString()).isEqualTo("0");
        assertThat(doc.get("createdAt").asString()).isEqualTo("2026-11-26T03:00:00.123456Z");
        assertThat(doc.get("updatedAt").asString()).as("six fractional digits, UTC").isEqualTo("2026-11-26T04:30:15.500000Z");
        assertThat(doc.has("resultSource")).as("onboarding-only field is never exposed").isFalse();
    }

    @Test void idsAndVersionsAreStringsEvenAtTheLongLimit() {
        ContentDocument document = document(Long.MAX_VALUE, Long.MAX_VALUE);
        ContentRevision revision = manual(Long.MAX_VALUE - 1, document, 1, "제목", "본문", null);
        ReflectionTestUtils.setField(document, "currentRevisionId", Long.MAX_VALUE - 1);

        JsonNode data = json(detail(document, revision, null, null));

        assertThat(data.get("document").get("contentDocumentId").asString()).isEqualTo("9223372036854775807");
        assertThat(data.get("document").get("version").asString()).isEqualTo("9223372036854775807");
        assertThat(data.get("document").get("currentRevisionId").asString()).isEqualTo("9223372036854775806");
        assertThat(data.get("currentRevision").get("contentRevisionId").asString()).isEqualTo("9223372036854775806");
        assertThat(data.get("currentRevision").get("contentDocumentId").asString()).isEqualTo("9223372036854775807");
    }

    @Test void documentThatHasOnlyADraftHasACurrentVersionAndNoConfirmedOne() {
        ContentDocument document = document(DOCUMENT, 1L);
        ContentRevision manual = manual(7L, document, 1, "직접 쓴 제목", "직접 쓴 본문", null);
        ReflectionTestUtils.setField(document, "currentRevisionId", 7L);

        JsonNode data = json(detail(document, manual, null, null));

        assertThat(data.get("document").get("state").asString()).isEqualTo("DRAFT");
        assertThat(data.get("document").get("confirmedRevisionId").isNull()).isTrue();
        assertThat(data.get("confirmedRevision").isNull()).isTrue();
        JsonNode current = data.get("currentRevision");
        assertThat(current.get("isCurrent").asBoolean()).isTrue();
        assertThat(current.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(current.get("confirmedAt").isNull()).isTrue();
    }

    @Test void sameVersionIsReturnedTwiceWhenCurrentAndConfirmedAreTheSame() {
        ContentDocument document = document(DOCUMENT, 2L);
        ContentRevision revision = manual(7L, document, 1, "제목", "본문", CONFIRMED);
        ReflectionTestUtils.setField(document, "currentRevisionId", 7L);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 7L);

        DocumentDetailResponse detail = detail(document, revision, revision, null);
        JsonNode data = json(detail);

        assertThat(detail.document().state()).isEqualTo("CONFIRMED");
        assertThat(data.get("currentRevision")).isEqualTo(data.get("confirmedRevision"));
        assertThat(data.get("currentRevision").get("isCurrent").asBoolean()).isTrue();
        assertThat(data.get("currentRevision").get("isLatestConfirmed").asBoolean()).isTrue();
        assertThat(data.get("currentRevision").get("confirmedAt").asString()).isEqualTo("2026-11-26T05:00:00.000000Z");
    }

    @Test void differentCurrentAndConfirmedVersionsKeepTheirOwnFlagsAndTheOldConfirmedAt() {
        ContentDocument document = document(DOCUMENT, 3L);
        ContentRevision confirmed = manual(7L, document, 1, "확정 제목", "확정 본문", CONFIRMED);
        ContentRevision current = ai(9L, document, 3, "초안 제목", "초안 본문", 70L);
        ContentRevision overtaken = manual(8L, document, 2, "중간", "중간", null);
        ReflectionTestUtils.setField(document, "currentRevisionId", 9L);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 7L);

        DocumentDetailResponse detail = detail(document, current, confirmed, null);
        JsonNode data = json(detail);

        assertThat(detail.document().state()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(data.get("document").get("currentRevisionId").asString()).isEqualTo("9");
        assertThat(data.get("document").get("confirmedRevisionId").asString()).isEqualTo("7");
        assertThat(data.get("currentRevision").get("isCurrent").asBoolean()).isTrue();
        assertThat(data.get("currentRevision").get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(data.get("confirmedRevision").get("isCurrent").asBoolean()).isFalse();
        assertThat(data.get("confirmedRevision").get("isLatestConfirmed").asBoolean()).isTrue();

        ContentRevisionResponse other = ContentRevisionResponse.from(overtaken, document, null);
        assertThat(other.isCurrent()).isFalse();
        assertThat(other.isLatestConfirmed()).as("a version that was never confirmed").isFalse();
    }

    @Test void stateFollowsThePointers() {
        assertThat(DocumentState.of(null, null)).isEqualTo(DocumentState.EMPTY);
        assertThat(DocumentState.of(5L, null)).isEqualTo(DocumentState.DRAFT);
        assertThat(DocumentState.of(5L, 5L)).isEqualTo(DocumentState.CONFIRMED);
        assertThat(DocumentState.of(6L, 5L)).isEqualTo(DocumentState.DRAFT_WITH_CONFIRMED_VERSION);
        assertThatIllegalStateException().as("EMPTY must not have a confirmed pointer")
                .isThrownBy(() -> DocumentState.of(null, 5L));
    }

    @Test void productMatchesWorkComparesTheDocumentProductWithTheWorksCurrentProduct() {
        ContentDocument document = document(DOCUMENT, 0L);
        assertThat(ContentDocumentResponse.from(document, PRODUCT).productMatchesWork()).isTrue();
        assertThat(ContentDocumentResponse.from(document, 99L).productMatchesWork()).isFalse();
        assertThat(ContentDocumentResponse.from(document, null).productMatchesWork())
                .as("a work without a product never matches").isFalse();
        assertThat(ContentDocumentResponse.from(document, 99L).productId()).as("document keeps its own product").isEqualTo("12");
    }

    // ---- ContentRevision(W1) ---------------------------------------------------------------------------

    @Test void aiRevisionCarriesItsJobAndTheServicesSourceChangedAndKeepsTextExactly() {
        ContentDocument document = document(DOCUMENT, 1L);
        String body = "  첫 줄\n\n둘째 줄  \n";
        ContentRevision revision = ai(9L, document, 2, " 제목 ", body, 70L);

        JsonNode json = json(ContentRevisionResponse.from(revision, document, false));

        assertThat(names(json)).containsExactly("contentRevisionId", "contentDocumentId", "revisionNo", "title",
                "body", "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed",
                "sourceChanged");
        assertThat(json.get("revisionNo").isInt()).as("JSON integer").isTrue();
        assertThat(json.get("revisionNo").asInt()).isEqualTo(2);
        assertThat(json.get("sourceType").asString()).isEqualTo("AI_GENERATED");
        assertThat(json.get("aiJobId").asString()).isEqualTo("70");
        assertThat(json.get("sourceChanged").isBoolean()).isTrue();
        assertThat(json.get("sourceChanged").asBoolean()).isFalse();
        assertThat(json.get("title").asString()).isEqualTo(" 제목 ");
        assertThat(json.get("body").asString()).isEqualTo(body);
        assertThat(json.get("createdAt").asString()).isEqualTo("2026-11-26T03:00:00.123456Z");
        assertThat(ContentRevisionResponse.from(revision, document, true).sourceChanged()).isTrue();
    }

    @Test void manualRevisionHasNullAiJobAndNullSourceChangedWrittenExplicitly() {
        ContentDocument document = document(DOCUMENT, 1L);
        ContentRevision revision = manual(7L, document, 1, "제목", "본문", null);

        JsonNode json = json(ContentRevisionResponse.from(revision, document, null));

        assertThat(json.get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(json.has("aiJobId")).isTrue();
        assertThat(json.get("aiJobId").isNull()).isTrue();
        assertThat(json.has("sourceChanged")).isTrue();
        assertThat(json.get("sourceChanged").isNull()).isTrue();
        assertThat(json.get("confirmedAt").isNull()).isTrue();
    }

    /**
     * W2-2-1(API B14.9): Entity 팩터리로 만든 AI 검토 반영 버전도 W1 응답 형식 그대로 변환된다. 필드 목록·순서는
     * W1과 같고, {@code aiJobId}와 {@code sourceChanged}는 생략되지 않은 명시적 null이다.
     */
    @Test void reviewAppliedRevisionHasNullAiJobAndNullSourceChangedWrittenExplicitly() {
        ContentDocument document = document(DOCUMENT, 2L);
        String body = "  고친 첫 줄\n\n둘째 줄  \n";
        ContentRevision revision = applied(8L, document, 2, " 제목 ", body, null);

        JsonNode json = json(ContentRevisionResponse.from(revision, document, null));

        assertThat(names(json)).containsExactly("contentRevisionId", "contentDocumentId", "revisionNo", "title",
                "body", "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed",
                "sourceChanged");
        assertThat(json.get("contentRevisionId").asString()).isEqualTo("8");
        assertThat(json.get("contentDocumentId").asString()).isEqualTo("41");
        assertThat(json.get("revisionNo").isInt()).isTrue();
        assertThat(json.get("revisionNo").asInt()).isEqualTo(2);
        assertThat(json.get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(json.has("aiJobId")).isTrue();
        assertThat(json.get("aiJobId").isNull()).as("검토 작업 ID를 넣지 않는다").isTrue();
        assertThat(json.has("sourceChanged")).isTrue();
        assertThat(json.get("sourceChanged").isNull()).as("자기 생성 스냅샷이 없다").isTrue();
        assertThat(json.get("confirmedAt").isNull()).isTrue();
        assertThat(json.get("createdAt").asString()).isEqualTo("2026-11-26T03:00:00.123456Z");
        assertThat(json.get("title").asString()).isEqualTo(" 제목 ");
        assertThat(json.get("body").asString()).isEqualTo(body);
        assertThat(json.get("isCurrent").asBoolean()).isFalse();
        assertThat(json.get("isLatestConfirmed").asBoolean()).isFalse();
    }

    /** W2-2-1: 반영 버전이 현재 글이고 이전 반영 버전이 확정본일 때 각자의 포인터 플래그와 과거 확정 시각을 유지한다. */
    @Test void reviewAppliedVersionsCanBeTheCurrentAndTheConfirmedVersion() {
        ContentDocument document = document(DOCUMENT, 4L);
        ContentRevision confirmed = applied(7L, document, 2, "확정 제목", "확정한 반영 본문", CONFIRMED);
        ContentRevision current = applied(9L, document, 3, "현재 제목", "다시 반영한 본문", null);
        ReflectionTestUtils.setField(document, "currentRevisionId", 9L);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 7L);

        JsonNode data = json(detail(document, current, confirmed, null));

        assertThat(data.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        JsonNode currentJson = data.get("currentRevision");
        assertThat(currentJson.get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(currentJson.get("isCurrent").asBoolean()).isTrue();
        assertThat(currentJson.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(currentJson.get("aiJobId").isNull()).isTrue();
        assertThat(currentJson.get("sourceChanged").isNull()).isTrue();
        JsonNode confirmedJson = data.get("confirmedRevision");
        assertThat(confirmedJson.get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(confirmedJson.get("isCurrent").asBoolean()).isFalse();
        assertThat(confirmedJson.get("isLatestConfirmed").asBoolean()).isTrue();
        assertThat(confirmedJson.get("confirmedAt").asString()).isEqualTo("2026-11-26T05:00:00.000000Z");

        ReflectionTestUtils.setField(document, "confirmedRevisionId", 9L);
        ReflectionTestUtils.setField(current, "confirmedAt", UPDATED);
        DocumentDetailResponse same = detail(document, current, current, null);
        assertThat(same.document().state()).as("현재 글 = 확정본").isEqualTo("CONFIRMED");
        assertThat(same.currentRevision()).isEqualTo(same.confirmedRevision());
        assertThat(same.currentRevision().isLatestConfirmed()).isTrue();
        assertThat(ContentRevisionResponse.from(confirmed, document, null).confirmedAt())
                .as("포인터가 옮겨 간 과거 반영 확정본의 확정 시각").isEqualTo("2026-11-26T05:00:00.000000Z");
    }

    // ---- EP-WR-13: WorkDocument ------------------------------------------------------------------------

    @Test void workWithoutADocumentAnswersNullDocumentNotAnEmptyDocumentAndNotAnError() {
        JsonNode body = json(ApiSuccess.of(new WorkDocumentResponse("31", null)));

        assertThat(names(body.get("data"))).containsExactly("workProjectId", "document");
        assertThat(body.get("data").get("workProjectId").asString()).isEqualTo("31");
        assertThat(body.get("data").get("document").isNull()).as("present as null").isTrue();
        assertThat(names(body)).containsExactly("data", "meta");
    }

    @Test void workWithAnEmptyDocumentIsDifferentFromWorkWithoutOne() {
        ContentDocument document = document(DOCUMENT, 0L);
        JsonNode data = json(new WorkDocumentResponse("31", detail(document, null, null, null)));

        assertThat(data.get("document").isNull()).isFalse();
        assertThat(data.get("document").get("document").get("state").asString()).isEqualTo("EMPTY");
        assertThat(data.get("document").get("currentRevision").isNull()).isTrue();
        assertThat(data.get("document").get("confirmedRevision").isNull()).isTrue();
    }

    // ---- invariants fail loudly (500), never answered as data ---------------------------------------------

    @Test void documentsThatAreNotWorkProductDescriptionsAreRejected() {
        ContentDocument result = ContentDocument.forResult(profile(1L), ResultSource.BRAND_DOCUMENT, CREATED);
        ReflectionTestUtils.setField(result, "contentDocumentId", 40L);
        ReflectionTestUtils.setField(result, "version", 0L);
        assertThatIllegalStateException().as("onboarding result document")
                .isThrownBy(() -> ContentDocumentResponse.from(result, null));

        ContentDocument withFunding = document(DOCUMENT, 0L);
        ReflectionTestUtils.setField(withFunding, "fundingPlanId", 5L);
        assertThatIllegalStateException().as("funding plan").isThrownBy(() -> ContentDocumentResponse.from(withFunding, PRODUCT));

        ContentDocument confirmedWithoutCurrent = document(DOCUMENT, 1L);
        ReflectionTestUtils.setField(confirmedWithoutCurrent, "confirmedRevisionId", 7L);
        assertThatIllegalStateException().as("confirmed pointer on an EMPTY document")
                .isThrownBy(() -> ContentDocumentResponse.from(confirmedWithoutCurrent, PRODUCT));
    }

    @Test void revisionsOfOtherDocumentsOrUnsupportedSourcesAreRejected() {
        ContentDocument document = document(DOCUMENT, 1L);
        ContentDocument other = document(DOCUMENT + 1, 1L);
        assertThatIllegalStateException().as("another document's version")
                .isThrownBy(() -> ContentRevisionResponse.from(manual(7L, other, 1, "제목", "본문", null), document, null));

        // W2-2-1(API B14.9): REVIEW_APPLIED는 정상 상품 소개글 버전이 되었고, 문답 결과용 COMPOSED만 계속 거절한다.
        ContentRevision composed = manual(7L, document, 1, "제목", "본문", CONFIRMED);
        ReflectionTestUtils.setField(composed, "sourceType", RevisionSourceType.COMPOSED);
        assertThatIllegalStateException().as("COMPOSED")
                .isThrownBy(() -> ContentRevisionResponse.from(composed, document, null))
                .withMessageContaining("COMPOSED");
        assertThat(ContentRevisionResponse.from(applied(8L, document, 2, "제목", "본문", null), document, null)
                .sourceType()).isEqualTo("REVIEW_APPLIED");
    }

    @Test void sourceChangedAndAiJobMustFitTheSourceType() {
        ContentDocument document = document(DOCUMENT, 1L);
        ContentRevision ai = ai(9L, document, 1, "제목", "본문", 70L);
        ContentRevision manual = manual(7L, document, 1, "제목", "본문", null);
        assertThatIllegalStateException().as("AI draft without sourceChanged")
                .isThrownBy(() -> ContentRevisionResponse.from(ai, document, null));
        assertThatIllegalStateException().as("manual edit with sourceChanged")
                .isThrownBy(() -> ContentRevisionResponse.from(manual, document, false));

        ReflectionTestUtils.setField(ai, "aiJobId", null);
        assertThatIllegalStateException().as("AI draft without a job")
                .isThrownBy(() -> ContentRevisionResponse.from(ai, document, false));
        ReflectionTestUtils.setField(manual, "aiJobId", 70L);
        assertThatIllegalStateException().as("manual edit with a job")
                .isThrownBy(() -> ContentRevisionResponse.from(manual, document, null));

        // W2-2-1: 반영 버전에 계산된 sourceChanged나 저장된 작업 ID가 있으면 데이터 불일치로 숨기지 않고 거절한다.
        ContentRevision applied = applied(8L, document, 2, "제목", "본문", null);
        for (Boolean changed : new Boolean[] {Boolean.TRUE, Boolean.FALSE}) {
            assertThatIllegalStateException().as("review applied with sourceChanged " + changed)
                    .isThrownBy(() -> ContentRevisionResponse.from(applied, document, changed))
                    .withMessageContaining("sourceChanged");
        }
        ReflectionTestUtils.setField(applied, "aiJobId", 71L);
        assertThatIllegalStateException().as("review applied with a job")
                .isThrownBy(() -> ContentRevisionResponse.from(applied, document, null))
                .withMessageContaining("AI job ID");
    }

    @Test void detailRejectsPartsThatDoNotMatchTheDocumentPointers() {
        ContentDocument document = document(DOCUMENT, 2L);
        ContentRevision revision = manual(7L, document, 1, "제목", "본문", CONFIRMED);
        ReflectionTestUtils.setField(document, "currentRevisionId", 7L);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 7L);
        ContentDocumentResponse mapped = ContentDocumentResponse.from(document, PRODUCT);
        ContentRevisionResponse part = ContentRevisionResponse.from(revision, document, null);

        assertThatIllegalStateException().as("pointer without its version")
                .isThrownBy(() -> new DocumentDetailResponse(mapped, null, part));
        assertThatIllegalStateException().as("confirmed pointer without its version")
                .isThrownBy(() -> new DocumentDetailResponse(mapped, part, null));

        ContentDocument emptyDocument = document(DOCUMENT, 0L);
        ContentDocumentResponse emptyMapped = ContentDocumentResponse.from(emptyDocument, PRODUCT);
        assertThatIllegalStateException().as("version given for a null pointer")
                .isThrownBy(() -> new DocumentDetailResponse(emptyMapped, part, null));

        ContentRevision anotherVersion = manual(8L, document, 2, "다른", "다른", null);
        ContentRevisionResponse wrongVersion = ContentRevisionResponse.from(anotherVersion, document, null);
        assertThatIllegalStateException().as("not the version the pointer names")
                .isThrownBy(() -> new DocumentDetailResponse(mapped, wrongVersion, part));

        ContentDocument staleDocument = document(DOCUMENT, 1L);
        ReflectionTestUtils.setField(staleDocument, "currentRevisionId", 9L);
        ContentRevisionResponse stale = ContentRevisionResponse.from(revision, staleDocument, null);
        assertThat(stale.isCurrent()).isFalse();
        assertThatIllegalStateException().as("flags computed from another document state")
                .isThrownBy(() -> new DocumentDetailResponse(mapped, stale, part));
    }

    @Test void workDocumentRejectsADocumentOfAnotherWorkDraft() {
        DocumentDetailResponse detail = detail(document(DOCUMENT, 0L), null, null, null);
        assertThat(new WorkDocumentResponse("31", detail).document()).isSameAs(detail);
        assertThatIllegalStateException().isThrownBy(() -> new WorkDocumentResponse("32", detail));
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    private static DocumentDetailResponse detail(ContentDocument document, ContentRevision current,
                                                 ContentRevision confirmed, Boolean aiSourceChanged) {
        Boolean currentChanged = current != null && current.getSourceType() == RevisionSourceType.AI_GENERATED
                ? (aiSourceChanged == null ? Boolean.FALSE : aiSourceChanged) : null;
        Boolean confirmedChanged = confirmed != null && confirmed.getSourceType() == RevisionSourceType.AI_GENERATED
                ? Boolean.FALSE : null;
        return new DocumentDetailResponse(ContentDocumentResponse.from(document, PRODUCT),
                current == null ? null : ContentRevisionResponse.from(current, document, currentChanged),
                confirmed == null ? null : ContentRevisionResponse.from(confirmed, document, confirmedChanged));
    }

    private static ContentDocument document(long id, long version) {
        CreatorProfile profile = profile(1L);
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", PRODUCT);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "dto-document-key-0001", "a".repeat(64), CREATED);
        ReflectionTestUtils.setField(work, "workProjectId", WORK);
        ContentDocument document = ContentDocument.forProductDescription(work, product, CREATED);
        ReflectionTestUtils.setField(document, "contentDocumentId", id);
        ReflectionTestUtils.setField(document, "version", version);
        ReflectionTestUtils.setField(document, "updatedAt", UPDATED);
        return document;
    }

    private static ContentRevision manual(long id, ContentDocument document, int no, String title, String body,
                                          Instant confirmedAt) {
        return revision(id, document, no, title, body, RevisionSourceType.MANUAL_EDIT, null, confirmedAt);
    }

    private static ContentRevision ai(long id, ContentDocument document, int no, String title, String body,
                                      long jobId) {
        return revision(id, document, no, title, body, RevisionSourceType.AI_GENERATED, jobId, null);
    }

    /**
     * W2-2-1: AI 검토 반영 버전을 운영 코드와 같은 {@link ContentRevision#reviewApplied} 팩터리로 만들고, DB가 정하는 ID와
     * (확정된 경우) 확정 시각만 반사로 채운다.
     */
    private static ContentRevision applied(long id, ContentDocument document, int no, String title, String body,
                                           Instant confirmedAt) {
        ContentRevision revision = ContentRevision.reviewApplied(document, no, title, body, CREATED);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        ReflectionTestUtils.setField(revision, "confirmedAt", confirmedAt);
        return revision;
    }

    private static ContentRevision revision(long id, ContentDocument document, int no, String title, String body,
                                            RevisionSourceType type, Long jobId, Instant confirmedAt) {
        ContentRevision revision = instance(ContentRevision.class);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        ReflectionTestUtils.setField(revision, "contentDocument", document);
        ReflectionTestUtils.setField(revision, "revisionNo", no);
        ReflectionTestUtils.setField(revision, "title", title);
        ReflectionTestUtils.setField(revision, "body", body);
        ReflectionTestUtils.setField(revision, "sourceType", type);
        ReflectionTestUtils.setField(revision, "aiJobId", jobId);
        ReflectionTestUtils.setField(revision, "confirmedAt", confirmedAt);
        ReflectionTestUtils.setField(revision, "createdAt", CREATED);
        return revision;
    }

    private static CreatorProfile profile(long id) {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", id);
        return profile;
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
