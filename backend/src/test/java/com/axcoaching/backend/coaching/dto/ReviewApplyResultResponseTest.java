package com.axcoaching.backend.coaching.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.dto.ContentDocumentResponse;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-4-1(API B14.4): EP-RV-05 응답 {@link ReviewApplyResultResponse}를 Spring 문맥·DB 없이 검증한다. 문서·버전·제안은
 * 운영 Entity 팩터리와 전이 메서드({@code ContentRevision.reviewApplied}, {@code ContentDocument.moveCurrent},
 * {@code ContentReviewSuggestion.apply})로 만들고, DB가 정하는 ID·JPA version만 반사로 채운다. 기존 W1·W2 응답 DTO를 그대로
 * 재사용하는지(필드 집합 불변)도 확인한다.
 */
class ReviewApplyResultResponseTest {
    private static final Instant T0 = Instant.parse("2026-12-04T01:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-04T01:05:00Z");
    private static final long APPLIED_REVISION = 12L;

    private final JsonMapper mapper;

    ReviewApplyResultResponseTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    /** 첫 반영: 새 REVIEW_APPLIED 버전이 현재 글이고 고른 제안 두 개가 같은 버전에 반영된 상태다. */
    @Test void serializesDocumentRevisionAndAppliedSuggestions() {
        ContentDocument document = document(APPLIED_REVISION);
        var result = ReviewApplyResultResponse.of(ContentDocumentResponse.from(document, 12L),
                revisionResponse(document), List.of(applied(1, 21L), applied(2, 22L)));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(result));

        assertThat(names(json)).containsExactly("document", "revision", "suggestions");
        assertThat(json.get("document").get("currentRevisionId").asString()).isEqualTo("12");
        assertThat(json.get("document").get("version").asString()).isEqualTo("2");
        assertThat(json.get("revision").get("sourceType").asString()).isEqualTo("REVIEW_APPLIED");
        assertThat(json.get("revision").get("aiJobId").isNull()).isTrue();
        assertThat(json.get("revision").get("sourceChanged").isNull()).isTrue();
        assertThat(json.get("revision").get("isCurrent").asBoolean()).isTrue();
        assertThat(json.get("revision").get("confirmedAt").isNull()).isTrue();
        assertThat(json.get("suggestions")).hasSize(2);
        assertThat(json.get("suggestions").get(0).get("sequenceNo").asInt()).isEqualTo(1);
        assertThat(json.get("suggestions").get(1).get("sequenceNo").asInt()).isEqualTo(2);
        assertThat(json.get("suggestions").get(0).get("decision").asString()).isEqualTo("APPLIED");
        assertThat(json.get("suggestions").get(0).get("appliedRevisionId").asString()).isEqualTo("12");
        assertThat(json.get("suggestions").get(0).get("version").asString()).isEqualTo("1");
        // 기존 DTO를 그대로 쓰므로 필드 집합이 W1·W2 계약과 같다.
        assertThat(names(json.get("revision"))).containsExactly("contentRevisionId", "contentDocumentId", "revisionNo",
                "title", "body", "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed",
                "sourceChanged");
        assertThat(names(json.get("suggestions").get(0))).containsExactly("contentReviewSuggestionId",
                "contentReviewId", "sequenceNo", "originalText", "replacementText", "reason", "startOffset",
                "endOffset", "decision", "appliedRevisionId", "decidedAt", "version", "createdAt", "updatedAt");
    }

    /** 제안 1개·3개 경계를 받고, 응답 목록은 변경할 수 없다. */
    @Test void acceptsOneAndThreeSuggestions() {
        ContentDocument document = document(APPLIED_REVISION);
        var doc = ContentDocumentResponse.from(document, 12L);
        var revision = revisionResponse(document);

        assertThat(ReviewApplyResultResponse.of(doc, revision, List.of(applied(1, 21L))).suggestions()).hasSize(1);
        var three = ReviewApplyResultResponse.of(doc, revision, List.of(applied(1, 21L), applied(2, 22L), applied(3, 23L)));
        assertThat(three.suggestions()).hasSize(3);
        assertThat(three.suggestions()).isUnmodifiable();
    }

    /** 반복 200: 반영 버전이 그 뒤 다른 저장으로 현재 글이 아니어도 그대로 보인다(서버가 되돌리지 않음). */
    @Test void acceptsAnAppliedVersionThatIsNoLongerCurrent() {
        ContentDocument document = document(APPLIED_REVISION);
        ContentRevisionResponse applied = revisionResponse(document);
        ContentDocument later = document(99L); // 문서 포인터가 다른 버전으로 이동한 뒤의 문서
        var result = ReviewApplyResultResponse.of(ContentDocumentResponse.from(later, 12L),
                new ContentRevisionResponse(applied.contentRevisionId(), applied.contentDocumentId(),
                        applied.revisionNo(), applied.title(), applied.body(), applied.sourceType(), applied.aiJobId(),
                        applied.confirmedAt(), applied.createdAt(), false, false, applied.sourceChanged()),
                List.of(applied(1, 21L)));

        assertThat(result.revision().isCurrent()).isFalse();
        assertThat(result.document().currentRevisionId()).isEqualTo("99");
    }

    /** 서로 맞지 않는 부분은 틀린 응답 대신 IllegalStateException(500)이 된다. */
    @Test void rejectsInconsistentParts() {
        ContentDocument document = document(APPLIED_REVISION);
        var doc = ContentDocumentResponse.from(document, 12L);
        var revision = revisionResponse(document);
        var s1 = ContentReviewSuggestionResponse.from(applied(1, 21L));
        var s2 = ContentReviewSuggestionResponse.from(applied(2, 22L));

        assertInvalid("no suggestions", () -> new ReviewApplyResultResponse(doc, revision, List.of()));
        assertInvalid("four suggestions", () -> new ReviewApplyResultResponse(doc, revision,
                List.of(s1, s2, withSequence(s1, 3, "23"), withSequence(s1, 4, "24"))));
        assertInvalid("descending sequence", () -> new ReviewApplyResultResponse(doc, revision, List.of(s2, s1)));
        assertInvalid("duplicate sequence", () -> new ReviewApplyResultResponse(doc, revision, List.of(s1, s1)));
        assertInvalid("another review", () -> new ReviewApplyResultResponse(doc, revision,
                List.of(s1, new ContentReviewSuggestionResponse("22", "8", 2, s2.originalText(), s2.replacementText(),
                        s2.reason(), s2.startOffset(), s2.endOffset(), s2.decision(), s2.appliedRevisionId(),
                        s2.decidedAt(), s2.version(), s2.createdAt(), s2.updatedAt()))));
        assertInvalid("another document", () -> new ReviewApplyResultResponse(doc, withRevision(revision,
                r -> new ContentRevisionResponse(r.contentRevisionId(), "999", r.revisionNo(), r.title(), r.body(),
                        r.sourceType(), r.aiJobId(), r.confirmedAt(), r.createdAt(), r.isCurrent(),
                        r.isLatestConfirmed(), r.sourceChanged())), List.of(s1)));
        assertInvalid("not a review applied version", () -> new ReviewApplyResultResponse(doc, withRevision(revision,
                r -> new ContentRevisionResponse(r.contentRevisionId(), r.contentDocumentId(), r.revisionNo(),
                        r.title(), r.body(), "MANUAL_EDIT", r.aiJobId(), r.confirmedAt(), r.createdAt(), r.isCurrent(),
                        r.isLatestConfirmed(), r.sourceChanged())), List.of(s1)));
        assertInvalid("current flag disagrees", () -> new ReviewApplyResultResponse(doc, withRevision(revision,
                r -> new ContentRevisionResponse(r.contentRevisionId(), r.contentDocumentId(), r.revisionNo(),
                        r.title(), r.body(), r.sourceType(), r.aiJobId(), r.confirmedAt(), r.createdAt(), false,
                        r.isLatestConfirmed(), r.sourceChanged())), List.of(s1)));
        assertInvalid("confirmed flag disagrees", () -> new ReviewApplyResultResponse(doc, withRevision(revision,
                r -> new ContentRevisionResponse(r.contentRevisionId(), r.contentDocumentId(), r.revisionNo(),
                        r.title(), r.body(), r.sourceType(), r.aiJobId(), r.confirmedAt(), r.createdAt(), r.isCurrent(),
                        true, r.sourceChanged())), List.of(s1)));
        assertInvalid("applied to another version", () -> new ReviewApplyResultResponse(doc, revision,
                List.of(new ContentReviewSuggestionResponse("21", "7", 1, s1.originalText(), s1.replacementText(),
                        s1.reason(), s1.startOffset(), s1.endOffset(), "APPLIED", "13", s1.decidedAt(), s1.version(),
                        s1.createdAt(), s1.updatedAt()))));
    }

    /** 반영되지 않은 제안(PENDING·DEFERRED)은 결과에 들어갈 수 없다. */
    @Test void rejectsSuggestionsThatAreNotApplied() {
        ContentDocument document = document(APPLIED_REVISION);
        var doc = ContentDocumentResponse.from(document, 12L);
        var revision = revisionResponse(document);

        ContentReviewSuggestion pending = suggestion(1, 21L);
        assertInvalid("pending", () -> ReviewApplyResultResponse.of(doc, revision, List.of(pending)));
        ContentReviewSuggestion deferred = suggestion(1, 21L);
        deferred.changeDecision(com.axcoaching.backend.coaching.entity.SuggestionDecision.DEFERRED, T1);
        assertInvalid("deferred", () -> ReviewApplyResultResponse.of(doc, revision, List.of(deferred)));
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** 문서(41)의 현재 글이 {@code currentRevisionId}이고 문서 version이 2인 W1 상품 소개글. */
    private static ContentDocument document(long currentRevisionId) {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", 12L);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "apply-result-work-key-01", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", 31L);
        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", 41L);
        ReflectionTestUtils.setField(document, "version", 2L);
        ContentRevision source = ContentRevision.manualEdit(document, 1, "유기 그릇", "첫 문장.", T0);
        ReflectionTestUtils.setField(source, "contentRevisionId", 11L);
        document.moveCurrent(source, T0);
        ContentRevision applied = ContentRevision.reviewApplied(document, 2, "유기 그릇", "고친 첫 문장.", T1);
        ReflectionTestUtils.setField(applied, "contentRevisionId", currentRevisionId);
        document.moveCurrent(applied, T1);
        return document;
    }

    /** 문서의 현재 글(반영 버전)을 W1 응답으로 만든다. */
    private static ContentRevisionResponse revisionResponse(ContentDocument document) {
        ContentRevision applied = ContentRevision.reviewApplied(document, 2, "유기 그릇", "고친 첫 문장.", T1);
        ReflectionTestUtils.setField(applied, "contentRevisionId", APPLIED_REVISION);
        return ContentRevisionResponse.from(applied, document, null);
    }

    private static ContentReview review() {
        ContentReview review = ContentReview.create(11L, 80L, "요약", null, null, T0);
        ReflectionTestUtils.setField(review, "contentReviewId", 7L);
        return review;
    }

    /** 저장 직후(version 0, PENDING)의 제안. */
    private static ContentReviewSuggestion suggestion(int sequence, long id) {
        ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review(), sequence, "첫 문장.", "고친 문장.",
                "뜻이 더 분명해요", sequence * 10, sequence * 10 + 4, T0);
        ReflectionTestUtils.setField(suggestion, "contentReviewSuggestionId", id);
        ReflectionTestUtils.setField(suggestion, "version", 0L);
        return suggestion;
    }

    /** 반영 뒤(version 1, APPLIED, 반영 버전 12)의 제안. */
    private static ContentReviewSuggestion applied(int sequence, long id) {
        ContentReviewSuggestion suggestion = suggestion(sequence, id);
        suggestion.apply(APPLIED_REVISION, T1);
        ReflectionTestUtils.setField(suggestion, "version", 1L);
        return suggestion;
    }

    private static ContentReviewSuggestionResponse withSequence(ContentReviewSuggestionResponse s, int sequence, String id) {
        return new ContentReviewSuggestionResponse(id, s.contentReviewId(), sequence, s.originalText(),
                s.replacementText(), s.reason(), s.startOffset(), s.endOffset(), s.decision(), s.appliedRevisionId(),
                s.decidedAt(), s.version(), s.createdAt(), s.updatedAt());
    }

    private static ContentRevisionResponse withRevision(ContentRevisionResponse r,
                                                        Function<ContentRevisionResponse, ContentRevisionResponse> change) {
        return change.apply(r);
    }

    private static void assertInvalid(String label, Runnable action) {
        assertThatIllegalStateException().as(label).isThrownBy(action::run);
    }

    private static List<String> names(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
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
