package com.axcoaching.backend.coaching.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.coaching.entity.ContentReview;
import com.axcoaching.backend.coaching.entity.ContentReviewSuggestion;
import com.axcoaching.backend.coaching.entity.SuggestionDecision;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.dto.ContentRevisionResponse;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import com.axcoaching.backend.writing.entity.RevisionSourceType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W2-2-2(API B14.4): EP-RV-02·03 응답 DTO({@link ContentReviewResponse}·{@link ContentReviewSuggestionResponse}·
 * {@link ReviewDetailResponse})를 Spring 문맥·DB 없이 검증한다. JSON은 운영과 같은 엄격 설정으로 직렬화한다.
 *
 * <p>검토·제안·원문 버전은 운영 코드와 같은 Entity 팩터리와 전이 메서드({@code ContentReview.create},
 * {@code ContentReviewSuggestion.create}·{@code changeDecision}·{@code apply}, {@code ContentRevision.manualEdit}·
 * {@code aiGenerated}·{@code reviewApplied}, {@code ContentDocument.moveCurrent})로 만들고, DB가 정하는 ID·JPA version만
 * 반사로 채운다. 잘못된 저장 상태(결정 조합 위반 등)는 Entity가 만들지 않으므로 그 경우에만 반사로 필드를 바꾼다.
 */
class ContentReviewDtoTest {
    private static final Instant T0 = Instant.parse("2026-11-30T04:00:00.123456789Z");
    private static final Instant T1 = Instant.parse("2026-11-30T04:05:00.5Z");
    private static final Instant T2 = Instant.parse("2026-11-30T04:10:00Z");
    private static final long DOCUMENT = 41L;
    private static final long SOURCE = 11L;
    private static final long REVIEW = 7L;
    private static final long REVIEW_JOB = 80L;
    /** 공백·줄바꿈·이모지(서로게이트 쌍)를 함께 담아 저장 문자열이 바뀌지 않는지 본다. */
    private static final String SUMMARY = "  전체적으로 단정해요.\n\n표현 두 곳을 다듬어 보세요 🪴 ";
    private static final List<String> REVIEW_FIELDS = List.of("contentReviewId", "contentDocumentId",
            "contentRevisionId", "sourceRevisionNo", "aiJobId", "summary", "missingInformation", "factsToVerify",
            "suggestionCount", "simulated", "isCurrentRevision", "sourceChanged", "createdAt");
    private static final List<String> SUGGESTION_FIELDS = List.of("contentReviewSuggestionId", "contentReviewId",
            "sequenceNo", "originalText", "replacementText", "reason", "startOffset", "endOffset", "decision",
            "appliedRevisionId", "decidedAt", "version", "createdAt", "updatedAt");
    private static final List<String> W1_REVISION_FIELDS = List.of("contentRevisionId", "contentDocumentId",
            "revisionNo", "title", "body", "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent",
            "isLatestConfirmed", "sourceChanged");

    private final JsonMapper mapper;

    /** 운영 API와 같은 엄격 JSON 설정(ApiJsonConfiguration)으로 직렬화기를 만든다. */
    ContentReviewDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    // ---- ContentReview ---------------------------------------------------------------------------------

    /** 모든 필드가 계약 순서대로 있고, ID는 문자열·번호와 개수는 정수·시각은 UTC 6자리이며 저장 문구는 그대로다. */
    @Test void reviewJsonHasEveryFieldWithItsTypeAndKeepsTheStoredText() {
        ContentDocument document = document();
        ContentRevision source = manual(document, 2);
        ContentReview review = review("  부족한 정보: 크기\n", "\t소재 비율 🪴");

        JsonNode json = json(ContentReviewResponse.from(review, source, new ContentReviewResponse.Derived(2, true, true, false)));

        assertThat(names(json)).isEqualTo(REVIEW_FIELDS);
        assertThat(json.get("contentReviewId").isString()).isTrue();
        assertThat(json.get("contentReviewId").asString()).isEqualTo("7");
        assertThat(json.get("contentDocumentId").asString()).as("원문 버전의 문서").isEqualTo("41");
        assertThat(json.get("contentRevisionId").asString()).isEqualTo("11");
        assertThat(json.get("sourceRevisionNo").isInt()).as("JSON 정수").isTrue();
        assertThat(json.get("sourceRevisionNo").asInt()).isEqualTo(2);
        assertThat(json.get("aiJobId").asString()).as("검토 작업").isEqualTo("80");
        assertThat(json.get("summary").asString()).isEqualTo(SUMMARY);
        assertThat(json.get("missingInformation").asString()).isEqualTo("  부족한 정보: 크기\n");
        assertThat(json.get("factsToVerify").asString()).isEqualTo("\t소재 비율 🪴");
        assertThat(json.get("suggestionCount").isInt()).isTrue();
        assertThat(json.get("suggestionCount").asInt()).isEqualTo(2);
        assertThat(json.get("simulated").isBoolean()).isTrue();
        assertThat(json.get("simulated").asBoolean()).isTrue();
        assertThat(json.get("isCurrentRevision").asBoolean()).isTrue();
        assertThat(json.get("sourceChanged").isBoolean()).isTrue();
        assertThat(json.get("sourceChanged").asBoolean()).isFalse();
        assertThat(json.get("createdAt").asString()).as("마이크로초까지 UTC").isEqualTo("2026-11-30T04:00:00.123456Z");
    }

    /** 선택 문구가 없으면 키를 생략하지 않고 명시적 null로 쓴다. */
    @Test void missingInformationAndFactsToVerifyAreWrittenAsExplicitNull() {
        ContentReview review = review(null, null);

        JsonNode json = json(ContentReviewResponse.from(review, manual(document(), 1), derived(0)));

        assertThat(json.has("missingInformation")).isTrue();
        assertThat(json.get("missingInformation").isNull()).isTrue();
        assertThat(json.has("factsToVerify")).isTrue();
        assertThat(json.get("factsToVerify").isNull()).isTrue();
    }

    /** 서비스가 계산한 파생값은 바꾸지 않고 그대로 옮긴다(제안 수 0·3, 불리언 세 개의 참·거짓 조합). */
    @Test void derivedValuesArePassedThroughExactlyAsGiven() {
        ContentReview review = review(null, null);
        ContentRevision source = manual(document(), 1);
        for (int count : new int[] {0, 3}) {
            for (boolean simulated : new boolean[] {true, false}) {
                for (boolean current : new boolean[] {true, false}) {
                    for (boolean changed : new boolean[] {true, false}) {
                        var derived = new ContentReviewResponse.Derived(count, simulated, current, changed);
                        JsonNode json = json(ContentReviewResponse.from(review, source, derived));
                        String label = count + "/" + simulated + "/" + current + "/" + changed;
                        assertThat(json.get("suggestionCount").asInt()).as(label).isEqualTo(count);
                        assertThat(json.get("simulated").asBoolean()).as(label).isEqualTo(simulated);
                        assertThat(json.get("isCurrentRevision").asBoolean()).as(label).isEqualTo(current);
                        assertThat(json.get("sourceChanged").asBoolean()).as(label).isEqualTo(changed);
                    }
                }
            }
        }
        for (int invalid : new int[] {-1, 4}) {
            assertThatIllegalStateException().as("suggestionCount " + invalid)
                    .isThrownBy(() -> new ContentReviewResponse.Derived(invalid, true, true, false));
        }
    }

    /** 세 가지 상품 소개글 유형 모두 원문으로 받을 수 있고 문서 ID·버전 번호를 그 버전에서 옮겨 적는다. */
    @Test void everyProductDescriptionTypeCanBeTheReviewedVersion() {
        ContentDocument document = document();
        for (ContentRevision source : List.of(manual(document, 1), ai(document, 2), applied(document, 3))) {
            ContentReviewResponse response = ContentReviewResponse.from(review(null, null), source, derived(0));
            assertThat(response.sourceRevisionNo()).as(source.getSourceType().name()).isEqualTo(source.getRevisionNo());
            assertThat(response.contentDocumentId()).isEqualTo("41");
        }
    }

    /** 검토가 가리키지 않는 버전, 저장 전 검토, 문서 없는 버전, 문답 결과 유형은 숨기지 않고 오류다. */
    @Test void reviewRejectsSourcesThatDoNotBelongToIt() {
        ContentDocument document = document();
        ContentReview review = review(null, null);
        ContentRevision other = manual(document, 1);
        ReflectionTestUtils.setField(other, "contentRevisionId", SOURCE + 1);
        assertThatIllegalStateException().as("다른 버전")
                .isThrownBy(() -> ContentReviewResponse.from(review, other, derived(0)));

        ContentReview unsaved = ContentReview.create(SOURCE, REVIEW_JOB, SUMMARY, null, null, T0);
        assertThatIllegalStateException().as("저장 전 검토")
                .isThrownBy(() -> ContentReviewResponse.from(unsaved, manual(document, 1), derived(0)));

        ContentRevision composed = manual(document, 1);
        ReflectionTestUtils.setField(composed, "sourceType", RevisionSourceType.COMPOSED);
        assertThatIllegalStateException().as("COMPOSED")
                .isThrownBy(() -> ContentReviewResponse.from(review, composed, derived(0)))
                .withMessageContaining("COMPOSED");

        ContentRevision orphan = manual(document, 1);
        ReflectionTestUtils.setField(orphan, "contentDocument", null);
        assertThatIllegalStateException().as("문서 없는 버전")
                .isThrownBy(() -> ContentReviewResponse.from(review, orphan, derived(0)));
    }

    // ---- ContentReviewSuggestion -----------------------------------------------------------------------

    /**
     * 결정 세 가지의 응답 형태: PENDING은 반영 버전·결정 시각 null, DEFERRED는 시각만, APPLIED는 둘 다 있다. ID·version은
     * 문자열, 순번·위치는 정수(이모지 뒤 위치는 UTF-16 단위)이며 문구는 저장된 그대로다.
     */
    @Test void suggestionJsonForEachDecision() {
        ContentReview review = review(null, null);
        // "원문🪴"은 UTF-16 4단위다. 위치 3~7은 앞의 3단위 뒤에서 시작하는 구간이다.
        ContentReviewSuggestion pending = suggestion(review, 1, 21L, 3, 7);

        JsonNode json = json(ContentReviewSuggestionResponse.from(pending));
        assertThat(names(json)).isEqualTo(SUGGESTION_FIELDS);
        assertThat(json.get("contentReviewSuggestionId").asString()).isEqualTo("21");
        assertThat(json.get("contentReviewId").asString()).isEqualTo("7");
        assertThat(json.get("sequenceNo").isInt()).isTrue();
        assertThat(json.get("sequenceNo").asInt()).isEqualTo(1);
        assertThat(json.get("startOffset").isInt()).isTrue();
        assertThat(json.get("startOffset").asInt()).isEqualTo(3);
        assertThat(json.get("endOffset").asInt()).isEqualTo(7);
        assertThat(json.get("originalText").asString()).isEqualTo("원문🪴\n");
        assertThat(json.get("replacementText").asString()).isEqualTo(" 다른 문장 🌿 ");
        assertThat(json.get("reason").asString()).isEqualTo("\t뜻을 분명히 해요\n");
        assertThat(json.get("decision").asString()).isEqualTo("PENDING");
        assertThat(json.has("appliedRevisionId") && json.get("appliedRevisionId").isNull()).isTrue();
        assertThat(json.has("decidedAt") && json.get("decidedAt").isNull()).isTrue();
        assertThat(json.get("version").isString()).isTrue();
        assertThat(json.get("version").asString()).isEqualTo("0");
        assertThat(json.get("createdAt").asString()).isEqualTo("2026-11-30T04:00:00.123456Z");
        assertThat(json.get("updatedAt").asString()).isEqualTo("2026-11-30T04:00:00.123456Z");

        ContentReviewSuggestion deferred = suggestion(review, 2, 22L, 10, 14);
        deferred.changeDecision(SuggestionDecision.DEFERRED, T1);
        ReflectionTestUtils.setField(deferred, "version", 1L);
        JsonNode deferredJson = json(ContentReviewSuggestionResponse.from(deferred));
        assertThat(deferredJson.get("decision").asString()).isEqualTo("DEFERRED");
        assertThat(deferredJson.get("appliedRevisionId").isNull()).isTrue();
        assertThat(deferredJson.get("decidedAt").asString()).isEqualTo("2026-11-30T04:05:00.500000Z");
        assertThat(deferredJson.get("updatedAt").asString()).isEqualTo("2026-11-30T04:05:00.500000Z");
        assertThat(deferredJson.get("version").asString()).isEqualTo("1");

        ContentReviewSuggestion applied = suggestion(review, 3, 23L, 20, 24);
        applied.apply(9L, T2);
        ReflectionTestUtils.setField(applied, "version", 2L);
        JsonNode appliedJson = json(ContentReviewSuggestionResponse.from(applied));
        assertThat(appliedJson.get("decision").asString()).isEqualTo("APPLIED");
        assertThat(appliedJson.get("appliedRevisionId").isString()).isTrue();
        assertThat(appliedJson.get("appliedRevisionId").asString()).isEqualTo("9");
        assertThat(appliedJson.get("decidedAt").asString()).isEqualTo("2026-11-30T04:10:00.000000Z");
        assertThat(appliedJson.get("version").asString()).isEqualTo("2");
    }

    /** 결정과 반영 버전·결정 시각의 잘못된 조합, 순번·위치 범위 위반, 저장 전 행은 500이 되며 오류 문구에 원문이 없다. */
    @Test void suggestionRejectsStoredStatesThatBreakTheDecisionRules() {
        ContentReview review = review(null, null);
        assertInvalid("PENDING + decidedAt", review, s -> ReflectionTestUtils.setField(s, "decidedAt", T1));
        assertInvalid("PENDING + appliedRevisionId", review, s -> ReflectionTestUtils.setField(s, "appliedRevisionId", 9L));
        assertInvalid("DEFERRED without decidedAt", review, s -> {
            s.changeDecision(SuggestionDecision.DEFERRED, T1);
            ReflectionTestUtils.setField(s, "decidedAt", null);
        });
        assertInvalid("DEFERRED + appliedRevisionId", review, s -> {
            s.changeDecision(SuggestionDecision.DEFERRED, T1);
            ReflectionTestUtils.setField(s, "appliedRevisionId", 9L);
        });
        assertInvalid("APPLIED without appliedRevisionId", review, s -> {
            s.apply(9L, T2);
            ReflectionTestUtils.setField(s, "appliedRevisionId", null);
        });
        assertInvalid("APPLIED without decidedAt", review, s -> {
            s.apply(9L, T2);
            ReflectionTestUtils.setField(s, "decidedAt", null);
        });
        assertInvalid("sequenceNo 0", review, s -> ReflectionTestUtils.setField(s, "sequenceNo", 0));
        assertInvalid("sequenceNo 4", review, s -> ReflectionTestUtils.setField(s, "sequenceNo", 4));
        assertInvalid("negative start", review, s -> ReflectionTestUtils.setField(s, "startOffset", -1));
        assertInvalid("empty range", review, s -> ReflectionTestUtils.setField(s, "endOffset", 3));
        assertInvalid("unsaved suggestion", review, s -> ReflectionTestUtils.setField(s, "contentReviewSuggestionId", null));
        assertInvalid("no version", review, s -> ReflectionTestUtils.setField(s, "version", null));
    }

    // ---- ReviewDetail ----------------------------------------------------------------------------------

    /** 제안이 없는 검토의 상세: 세 필드 순서, 제안은 빈 배열, 원문 버전은 W1 ContentRevision 형태 그대로. */
    @Test void detailWithoutSuggestionsHasAnEmptyArray() {
        ContentDocument document = document();
        ContentRevision source = manual(document, 1);
        ContentReviewResponse review = ContentReviewResponse.from(review(null, null), source, derived(0));

        JsonNode body = json(ApiSuccess.of(ReviewDetailResponse.of(review, w1(source, document, null), List.of())));

        assertThat(names(body)).containsExactly("data", "meta");
        JsonNode data = body.get("data");
        assertThat(names(data)).containsExactly("review", "sourceRevision", "suggestions");
        assertThat(data.get("suggestions").isArray()).isTrue();
        assertThat(data.get("suggestions")).isEmpty();
        assertThat(names(data.get("review"))).isEqualTo(REVIEW_FIELDS);
        assertThat(names(data.get("sourceRevision"))).isEqualTo(W1_REVISION_FIELDS);
        assertThat(data.get("sourceRevision").get("contentRevisionId").asString())
                .isEqualTo(data.get("review").get("contentRevisionId").asString());
    }

    /** 제안 3개는 서비스가 넘긴 순번 오름차순 그대로 나오고, 목록은 바꿀 수 없는 복사본이다. */
    @Test void detailWithThreeSuggestionsKeepsTheSequenceOrder() {
        ContentDocument document = document();
        ContentRevision source = manual(document, 1);
        ContentReview entity = review(null, null);
        ContentReviewSuggestion deferred = suggestion(entity, 2, 22L, 10, 14);
        deferred.changeDecision(SuggestionDecision.DEFERRED, T1);
        List<ContentReviewSuggestion> suggestions = new ArrayList<>(List.of(
                suggestion(entity, 1, 21L, 0, 4), deferred, suggestion(entity, 3, 23L, 20, 24)));

        ReviewDetailResponse detail = ReviewDetailResponse.of(
                ContentReviewResponse.from(entity, source, derived(3)), w1(source, document, null), suggestions);
        suggestions.clear();

        JsonNode json = json(detail);
        assertThat(json.get("suggestions")).hasSize(3);
        List<Integer> order = new ArrayList<>();
        json.get("suggestions").forEach(s -> order.add(s.get("sequenceNo").asInt()));
        assertThat(order).containsExactly(1, 2, 3);
        assertThat(json.get("suggestions").get(1).get("decision").asString()).isEqualTo("DEFERRED");
        assertThatThrownBy(() -> detail.suggestions().add(detail.suggestions().get(0)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    /** MANUAL_EDIT·AI_GENERATED·REVIEW_APPLIED 원문 모두 W1 응답 규칙대로 들어가며, 현재 글 표시가 검토와 맞는다. */
    @Test void detailSourceRevisionUsesTheW1ShapeForEverySourceType() {
        ContentDocument document = document();
        record Case(ContentRevision source, Boolean sourceChanged, String aiJobId) {}
        for (Case c : List.of(new Case(manual(document, 1), null, null), new Case(ai(document, 2), Boolean.TRUE, "70"),
                new Case(applied(document, 3), null, null))) {
            // 원문 버전을 현재 글로 둔 상태: 검토의 isCurrentRevision과 원문의 isCurrent가 모두 true여야 한다.
            ReflectionTestUtils.setField(document, "currentRevisionId", SOURCE);
            var review = ContentReviewResponse.from(review(null, null), c.source(),
                    new ContentReviewResponse.Derived(0, true, true, false));
            JsonNode source = json(ReviewDetailResponse.of(review, w1(c.source(), document, c.sourceChanged()), List.of()))
                    .get("sourceRevision");
            String type = c.source().getSourceType().name();
            assertThat(names(source)).as(type).isEqualTo(W1_REVISION_FIELDS);
            assertThat(source.get("sourceType").asString()).isEqualTo(type);
            assertThat(source.get("isCurrent").asBoolean()).isTrue();
            assertThat(source.get("revisionNo").asInt()).isEqualTo(c.source().getRevisionNo());
            if (c.aiJobId() == null) {
                assertThat(source.get("aiJobId").isNull()).as(type).isTrue();
                assertThat(source.get("sourceChanged").isNull()).as(type).isTrue();
            } else {
                assertThat(source.get("aiJobId").asString()).as("원문 생성 작업 ≠ 검토 작업").isEqualTo(c.aiJobId());
                assertThat(source.get("sourceChanged").asBoolean()).as("원문의 생성 기준 값, 검토와 별개").isTrue();
            }
        }
    }

    /** 서로 맞지 않는 부분(다른 버전·문서·번호, 현재 글 표시, 제안 수, 다른 검토의 제안, 순번 역순·중복)은 500이다. */
    @Test void detailRejectsPartsThatDoNotBelongTogether() {
        ContentDocument document = document();
        ContentRevision source = manual(document, 2);
        ContentReview entity = review(null, null);
        ContentReviewResponse review = ContentReviewResponse.from(entity, source, derived(0));
        ContentRevisionResponse w1 = w1(source, document, null);

        assertThatIllegalStateException().as("다른 버전").isThrownBy(() -> new ReviewDetailResponse(review,
                copy(w1, "12", w1.contentDocumentId(), w1.revisionNo(), w1.isCurrent()), List.of()));
        assertThatIllegalStateException().as("다른 문서").isThrownBy(() -> new ReviewDetailResponse(review,
                copy(w1, w1.contentRevisionId(), "42", w1.revisionNo(), w1.isCurrent()), List.of()));
        assertThatIllegalStateException().as("다른 번호").isThrownBy(() -> new ReviewDetailResponse(review,
                copy(w1, w1.contentRevisionId(), w1.contentDocumentId(), 3, w1.isCurrent()), List.of()));
        assertThatIllegalStateException().as("현재 글 표시 불일치").isThrownBy(() -> new ReviewDetailResponse(review,
                copy(w1, w1.contentRevisionId(), w1.contentDocumentId(), w1.revisionNo(), true), List.of()));

        ContentReviewSuggestionResponse first = ContentReviewSuggestionResponse.from(suggestion(entity, 1, 21L, 0, 4));
        ContentReviewSuggestionResponse second = ContentReviewSuggestionResponse.from(suggestion(entity, 2, 22L, 10, 14));
        assertThatIllegalStateException().as("제안 수 불일치")
                .isThrownBy(() -> new ReviewDetailResponse(review, w1, List.of(first)));
        ContentReviewResponse two = ContentReviewResponse.from(entity, source, derived(2));
        assertThatIllegalStateException().as("역순")
                .isThrownBy(() -> new ReviewDetailResponse(two, w1, List.of(second, first)));
        assertThatIllegalStateException().as("순번 중복")
                .isThrownBy(() -> new ReviewDetailResponse(two, w1, List.of(first, first)));

        ContentReview otherReview = ContentReview.create(SOURCE, REVIEW_JOB + 1, SUMMARY, null, null, T0);
        ReflectionTestUtils.setField(otherReview, "contentReviewId", REVIEW + 1);
        ContentReviewSuggestionResponse foreign = ContentReviewSuggestionResponse.from(suggestion(otherReview, 2, 31L, 10, 14));
        assertThatIllegalStateException().as("다른 검토의 제안")
                .isThrownBy(() -> new ReviewDetailResponse(two, w1, List.of(first, foreign)));
        assertThat(new ReviewDetailResponse(two, w1, List.of(first, second)).suggestions()).hasSize(2);
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** 같은 문서(41)의 W1 상품 소개글. 프로필·상품·작업은 ID만 필요하므로 반사로 채운다. */
    private static ContentDocument document() {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", 12L);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "review-dto-work-key-01", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", 31L);
        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", DOCUMENT);
        ReflectionTestUtils.setField(document, "version", 1L);
        return document;
    }

    /** 검토 원문 ID(11)로 저장된 직접 수정 버전. */
    private static ContentRevision manual(ContentDocument document, int no) {
        return persisted(ContentRevision.manualEdit(document, no, "유기 그릇", "첫 문장.", T0));
    }

    /** 검토 원문 ID(11)로 저장된 AI 초안(생성 작업 70). */
    private static ContentRevision ai(ContentDocument document, int no) {
        return persisted(ContentRevision.aiGenerated(document, no, "유기 그릇", "첫 문장.", 70L, T0));
    }

    /** 검토 원문 ID(11)로 저장된 검토 반영 버전(작업 ID 없음). */
    private static ContentRevision applied(ContentDocument document, int no) {
        return persisted(ContentRevision.reviewApplied(document, no, "유기 그릇", "고친 첫 문장.", T0));
    }

    private static ContentRevision persisted(ContentRevision revision) {
        ReflectionTestUtils.setField(revision, "contentRevisionId", SOURCE);
        return revision;
    }

    /** 원문 11을 검토한 저장된 검토(ID 7, 검토 작업 80). */
    private static ContentReview review(String missingInformation, String factsToVerify) {
        ContentReview review = ContentReview.create(SOURCE, REVIEW_JOB, SUMMARY, missingInformation, factsToVerify, T0);
        ReflectionTestUtils.setField(review, "contentReviewId", REVIEW);
        return review;
    }

    /** 저장 직후(version 0, PENDING)의 제안. 문구에 공백·줄바꿈·이모지를 넣는다. */
    private static ContentReviewSuggestion suggestion(ContentReview review, int sequence, long id, int start, int end) {
        ContentReviewSuggestion suggestion = ContentReviewSuggestion.create(review, sequence, "원문🪴\n",
                "\t뜻을 분명히 해요\n", " 다른 문장 🌿 ", start, end, T0);
        ReflectionTestUtils.setField(suggestion, "contentReviewSuggestionId", id);
        ReflectionTestUtils.setField(suggestion, "version", 0L);
        return suggestion;
    }

    private static ContentReviewResponse.Derived derived(int count) {
        return new ContentReviewResponse.Derived(count, true, false, false);
    }

    /** writing이 만드는 W1 원문 버전 응답(EP-RV-03의 sourceRevision과 같은 경로). */
    private static ContentRevisionResponse w1(ContentRevision source, ContentDocument document, Boolean sourceChanged) {
        return ContentRevisionResponse.from(source, document, sourceChanged);
    }

    /** 일부 소속 값만 바꾼 W1 응답(불일치 사례용). */
    private static ContentRevisionResponse copy(ContentRevisionResponse r, String revisionId, String documentId,
                                                int revisionNo, boolean isCurrent) {
        return new ContentRevisionResponse(revisionId, documentId, revisionNo, r.title(), r.body(), r.sourceType(),
                r.aiJobId(), r.confirmedAt(), r.createdAt(), isCurrent, r.isLatestConfirmed(), r.sourceChanged());
    }

    /** 정상 제안을 만든 뒤 {@code corrupt}로 저장 상태를 깨뜨려 변환이 거절하는지, 오류 문구에 원문이 없는지 본다. */
    private static void assertInvalid(String label, ContentReview review,
                                      java.util.function.Consumer<ContentReviewSuggestion> corrupt) {
        ContentReviewSuggestion suggestion = suggestion(review, 1, 21L, 3, 7);
        corrupt.accept(suggestion);
        assertThatIllegalStateException().as(label).isThrownBy(() -> ContentReviewSuggestionResponse.from(suggestion))
                .withMessageNotContaining("원문");
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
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
