package com.axcoaching.backend.writing.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.json.ApiJsonConfiguration;
import com.axcoaching.backend.global.response.ApiSuccess;
import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.work.dto.WorkListQuery;
import com.axcoaching.backend.work.entity.WorkProject;
import com.axcoaching.backend.writing.entity.ContentDocument;
import com.axcoaching.backend.writing.entity.ContentRevision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W1-2-3: request and response DTOs of EP-WR-06/07/08/10 (API B13.4, B13.7, B8.1, 3.1~3.3, 3.7). No Spring
 * context or database; JSON binding uses the shared strict customizer (a {@link JacksonException} is what the
 * handler answers with 400). Document and version states are produced with the real entity methods
 * ({@code manualEdit}, {@code moveCurrent}, {@code confirmCurrent}); only the database-assigned IDs and the
 * JPA version are set through reflection. The service decisions (no-op, version check, repeat order, which
 * repository list to call) are not part of these DTOs.
 */
class ProductDescriptionRevisionDtoTest {
    private static final Instant T0 = Instant.parse("2026-11-27T03:00:00.123456789Z");
    private static final Instant T1 = Instant.parse("2026-11-27T03:10:00Z");
    private static final Instant T2 = Instant.parse("2026-11-27T03:20:00.5Z");
    private static final Instant T3 = Instant.parse("2026-11-27T03:30:00Z");
    private static final long DOCUMENT = 41L;
    private static final long PRODUCT = 12L;

    private final JsonMapper mapper;

    ProductDescriptionRevisionDtoTest() {
        var builder = JsonMapper.builder();
        new ApiJsonConfiguration().strictApiJson().customize(builder);
        mapper = builder.build();
    }

    // ---- EP-WR-06 query -------------------------------------------------------------------------------

    @Test void listQueryDefaultsAndAcceptedValues() {
        assertThat(query(Map.of())).isEqualTo(new RevisionListQuery(0, 20, false));
        assertThat(query(Map.of("page", "3", "size", "1", "confirmedOnly", "true")))
                .isEqualTo(new RevisionListQuery(3, 1, true));
        assertThat(query(Map.of("size", "100", "confirmedOnly", "false"))).isEqualTo(new RevisionListQuery(0, 100, false));
        assertThat(query(Map.of("page", "2147483647", "size", "1"))).extracting(RevisionListQuery::page)
                .isEqualTo(Integer.MAX_VALUE);
        assertThat(query(Map.of("page", "107374182"))).as("default size 20: offset 2147483640")
                .isEqualTo(new RevisionListQuery(107374182, 20, false));
        var pageable = query(Map.of("page", "2", "size", "5")).pageable();
        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(5);
        assertThat(pageable.getSort().isUnsorted()).as("the repository owns the order").isTrue();
    }

    @Test void listQueryRejectsMalformedValuesWith400AndOutOfRangeWith422() {
        for (String bad : new String[] {"", " 1", "1 ", "01", "+1", "1.0", "1e2", "abc", "-0"}) {
            assertThat(code(() -> query(Map.of("size", bad)))).as("size '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
            assertThat(code(() -> query(Map.of("page", bad)))).as("page '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        for (String bad : new String[] {"", "TRUE", "True", " true", "true ", "1", "0", "yes", "null"}) {
            assertThat(code(() -> query(Map.of("confirmedOnly", bad)))).as("confirmedOnly '" + bad + "'")
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThat(code(() -> RevisionListQuery.parse(Map.of("confirmedOnly", new String[] {"true", "true"}))))
                .as("repeated").isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> query(Map.of("sort", "revisionNo")))).isEqualTo(ErrorCode.INVALID_REQUEST);
        assertThat(code(() -> query(Map.of("confirmedOnly", "1", "size", "101")))).as("400 before 422")
                .isEqualTo(ErrorCode.INVALID_REQUEST);

        assertFieldErrors(() -> query(Map.of("size", "0")), "size");
        assertFieldErrors(() -> query(Map.of("size", "101")), "size");
        assertFieldErrors(() -> query(Map.of("page", "-1")), "page");
        assertFieldErrors(() -> query(Map.of("page", "2147483648")), "page");
        assertFieldErrors(() -> query(Map.of("page", "2147483647")), "page"); // default size 20: offset > int
        assertFieldErrors(() -> query(Map.of("page", "21474837", "size", "100", "confirmedOnly", "true")), "page");
        assertFieldErrors(() -> query(Map.of("page", "99999999999999999999", "size", "-5")), "page", "size");
    }

    /** Same shared parser as D-WK-01: every page/size input gets the same outcome (sizes within both limits). */
    @Test void listQueryPageRulesMatchTheWorkList() {
        for (String value : new String[] {"0", "1", "100", "101", "-1", "", "01", "1.0", " 1", "99999999999999999999"}) {
            for (String name : new String[] {"page", "size"}) {
                Map<String, String> input = Map.of(name, value);
                Object work = outcome(() -> WorkListQuery.parse(params(input)).page());
                Object revisions = outcome(() -> query(input).page());
                assertThat(revisions).as(name + "=" + value).isEqualTo(work);
            }
        }
    }

    // ---- EP-WR-08 RevisionCreate ----------------------------------------------------------------------

    @Test void revisionCreateKeepsTitleAndBodyExactlyAsSent() {
        String title = "  유기 그릇 🍚 상세 ";
        String body = "\n  첫 문단, 놋쇠 방짜.\n\n\t둘째 문단 😀\u200B  \r\n";
        RevisionCreateCommand command = create(json("3", title, body));

        assertThat(command.expectedVersion()).isEqualTo(3);
        assertThat(command.title()).as("no trim, no normalization").isEqualTo(title);
        assertThat(command.body()).isEqualTo(body);
        assertThat(create(json("0", "제", "본")).expectedVersion()).as("version 0 is a valid first version").isZero();
        assertThat(create(json("9223372036854775807", "제", "본")).expectedVersion()).isEqualTo(Long.MAX_VALUE);
        assertThat(create(json("1", "\u200B", "\u200B")).title()).as("zero-width space is content").isEqualTo("\u200B");
    }

    @Test void revisionCreateRequiresNonBlankTitleAndBody() {
        assertFieldErrors(() -> create("{}"), "expectedVersion", "title", "body");
        assertFieldErrors(() -> create("{\"expectedVersion\":null,\"title\":null,\"body\":null}"),
                "expectedVersion", "title", "body");
        for (String blank : new String[] {"", " ", "\n\n", "\t\r\n", "\u3000", "\u00A0", "\uFEFF", "\u2028"}) {
            assertFieldErrors(() -> create(json("1", blank, "본문")), "title");
            assertFieldErrors(() -> create(json("1", "제목", blank)), "body");
        }
    }

    @Test void revisionCreateLimitsTheStoredTextInUtf16Units() {
        assertThat(create(json("1", "가".repeat(300), "본문")).title()).hasSize(300);
        assertFieldErrors(() -> create(json("1", "가".repeat(301), "본문")), "title");
        // the limit counts the kept leading/trailing spaces (stored value), not the trimmed 299
        assertFieldErrors(() -> create(json("1", " " + "가".repeat(299) + " ", "본문")), "title");
        assertThat(create(json("1", "😀".repeat(150), "본문")).title()).as("150 pairs = 300 units").hasSize(300);
        assertFieldErrors(() -> create(json("1", "😀".repeat(151), "본문")), "title");

        String longest = "가".repeat(50_000);
        assertThat(create(json("1", "제목", longest)).body()).hasSize(50_000);
        assertFieldErrors(() -> create(json("1", "제목", longest + "가")), "body");
        assertFieldErrors(() -> create(json("1", "제목", "😀".repeat(25_000) + "a")), "body");
        assertThat(create(json("1", "제목", "a\n".repeat(25_000))).body()).as("line breaks count, kept").hasSize(50_000);
    }

    @Test void revisionCreateRejectsUnpairedSurrogates() {
        assertFieldErrors(() -> create(json("1", "제목\uD83D", "본문")), "title");
        assertFieldErrors(() -> create(json("1", "제목", "\uDE00본문")), "body");
    }

    @Test void revisionCreateJsonShapeAndVersionFormat() {
        for (String bad : new String[] {
                "{\"expectedVersion\":1,\"title\":\"제목\",\"body\":\"본문\"}",
                "{\"expectedVersion\":\"1\",\"title\":300,\"body\":\"본문\"}",
                "{\"expectedVersion\":\"1\",\"title\":\"제목\",\"body\":true}",
                "{\"expectedVersion\":\"1\",\"title\":[\"제목\"],\"body\":\"본문\"}",
                "{\"expectedVersion\":\"1\",\"title\":\"제목\",\"body\":{\"text\":\"본문\"}}",
                "{\"expectedVersion\":\"1\",\"title\":\"제목\",\"body\":\"본문\",\"expectedCurrentRevisionId\":\"7\"}",
                "{\"expectedVersion\":\"1\",\"title\":\"제목\",\"body\":\"본문\",\"sourceType\":\"AI_GENERATED\"}",
                "{\"expectedVersion\":\"1\",\"title\":\"제목\",\"title\":\"다른\",\"body\":\"본문\"}",
                "[]"}) {
            assertThatThrownBy(() -> create(bad)).as(bad).isInstanceOf(JacksonException.class);
        }
        for (String bad : new String[] {"", "-1", "01", "1.0", " 1", "+1", "9223372036854775808", "1e3"}) {
            assertThat(code(() -> create(json(bad, "제목", "본문")))).as("version '" + bad + "'")
                    .isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        assertThat(code(() -> create(json("x", " ", null)))).as("malformed version 400 wins over field 422")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    // ---- EP-WR-10 ConfirmRevision ---------------------------------------------------------------------

    @Test void confirmRevisionParsesBothDecimalStrings() {
        ConfirmRevisionCommand command = confirmBody("{\"expectedVersion\":\"0\",\"contentRevisionId\":\"9223372036854775807\"}");
        assertThat(command).isEqualTo(new ConfirmRevisionCommand(0, Long.MAX_VALUE));

        assertFieldErrors(() -> confirmBody("{}"), "expectedVersion", "contentRevisionId");
        assertFieldErrors(() -> confirmBody("{\"expectedVersion\":\"2\",\"contentRevisionId\":null}"), "contentRevisionId");
        for (String bad : new String[] {"0", "-1", "07", "", "7.0", "9223372036854775808"}) {
            assertThat(code(() -> confirmBody("{\"expectedVersion\":\"2\",\"contentRevisionId\":\"" + bad + "\"}")))
                    .as("revision ID '" + bad + "'").isEqualTo(ErrorCode.INVALID_REQUEST);
        }
        for (String bad : new String[] {
                "{\"expectedVersion\":\"2\",\"contentRevisionId\":7}",
                "{\"expectedVersion\":2,\"contentRevisionId\":\"7\"}",
                "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"7\",\"confirmedAt\":\"2026-11-27T00:00:00Z\"}",
                "{\"expectedVersion\":\"2\",\"contentRevisionId\":\"7\",\"contentRevisionId\":\"8\"}"}) {
            assertThatThrownBy(() -> confirmBody(bad)).as(bad).isInstanceOf(JacksonException.class);
        }
    }

    // ---- EP-WR-06 / 07 responses ----------------------------------------------------------------------

    @Test void versionListUsesTheCommonPageShapeAndPointerFlags() {
        History h = history();
        List<ContentRevision> newestFirst = List.of(h.v4, h.v3, h.v2, h.v1);
        JsonNode body = json(ApiSuccess.of(page(h.document, newestFirst.subList(0, 2), 0, 2, 4)));

        assertThat(names(body)).containsExactly("data", "meta");
        assertThat(body.get("meta").get("replayed").asBoolean()).isFalse();
        JsonNode data = body.get("data");
        assertThat(names(data)).containsExactly("items", "page", "size", "totalElements", "totalPages", "hasNext");
        assertThat(data.get("page").isInt()).isTrue();
        assertThat(data.get("size").asInt()).isEqualTo(2);
        assertThat(data.get("totalElements").isString()).as("64-bit count as decimal string").isTrue();
        assertThat(data.get("totalElements").asString()).isEqualTo("4");
        assertThat(data.get("totalPages").asInt()).isEqualTo(2);
        assertThat(data.get("hasNext").asBoolean()).isTrue();

        JsonNode draft = data.get("items").get(0);
        JsonNode latest = data.get("items").get(1);
        assertThat(names(draft)).containsExactly("contentRevisionId", "contentDocumentId", "revisionNo", "title", "body",
                "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed", "sourceChanged");
        assertThat(draft.get("revisionNo").isInt()).isTrue();
        assertThat(draft.get("revisionNo").asInt()).isEqualTo(4);
        assertThat(draft.get("isCurrent").asBoolean()).isTrue();
        assertThat(draft.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(draft.get("confirmedAt").isNull()).isTrue();
        assertThat(draft.get("aiJobId").isNull()).isTrue();
        assertThat(draft.get("sourceChanged").isNull()).as("MANUAL_EDIT: written as null").isTrue();
        assertThat(latest.get("isCurrent").asBoolean()).isFalse();
        assertThat(latest.get("isLatestConfirmed").asBoolean()).isTrue();
        assertThat(latest.get("confirmedAt").asString()).isEqualTo("2026-11-27T03:30:00.000000Z");

        JsonNode rest = json(page(h.document, newestFirst.subList(2, 4), 1, 2, 4));
        JsonNode never = rest.get("items").get(0);
        JsonNode past = rest.get("items").get(1);
        assertThat(rest.get("hasNext").asBoolean()).isFalse();
        assertThat(never.get("confirmedAt").isNull()).isTrue();
        assertThat(never.get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(past.get("revisionNo").asInt()).isEqualTo(1);
        assertThat(past.get("confirmedAt").asString()).as("past confirmed version keeps its time")
                .isEqualTo("2026-11-27T03:10:00.000000Z");
        assertThat(past.get("isLatestConfirmed").asBoolean()).as("has confirmedAt, but is not the pointer").isFalse();
        assertThat(past.get("isCurrent").asBoolean()).isFalse();

        JsonNode confirmedOnly = json(page(h.document, List.of(h.v3, h.v1), 0, 20, 2));
        assertThat(confirmedOnly.get("items")).extracting(n -> n.get("isLatestConfirmed").asBoolean())
                .containsExactly(true, false);
    }

    @Test void emptyPagesKeepTheirTotals() {
        History h = history();
        ContentDocument empty = document(DOCUMENT + 1, 0);
        JsonNode none = json(page(empty, List.of(), 0, 20, 0));
        assertThat(none.get("items").isArray()).isTrue();
        assertThat(none.get("items")).isEmpty();
        assertThat(none.get("totalElements").asString()).isEqualTo("0");
        assertThat(none.get("totalPages").asInt()).isZero();
        assertThat(none.get("hasNext").asBoolean()).isFalse();

        JsonNode filteredOut = json(page(h.document, List.of(), 0, 20, 0));
        assertThat(filteredOut.get("totalElements").asString()).as("no confirmed version (filter), document not empty")
                .isEqualTo("0");

        JsonNode beyond = json(page(h.document, List.of(), 3, 2, 4));
        assertThat(beyond.get("items")).isEmpty();
        assertThat(beyond.get("page").asInt()).as("requested page echoed").isEqualTo(3);
        assertThat(beyond.get("size").asInt()).isEqualTo(2);
        assertThat(beyond.get("totalElements").asString()).as("past the last page: totals kept").isEqualTo("4");
        assertThat(beyond.get("totalPages").asInt()).isEqualTo(2);
        assertThat(beyond.get("hasNext").asBoolean()).isFalse();
    }

    @Test void versionDetailIsTheSameRevisionShapeWithoutEntityInternals() {
        History h = history();
        JsonNode body = json(ApiSuccess.of(ContentRevisionResponse.from(h.v1, h.document, null)));
        JsonNode data = body.get("data");
        assertThat(names(data)).containsExactly("contentRevisionId", "contentDocumentId", "revisionNo", "title", "body",
                "sourceType", "aiJobId", "confirmedAt", "createdAt", "isCurrent", "isLatestConfirmed", "sourceChanged");
        assertThat(data.get("contentRevisionId").asString()).isEqualTo("101");
        assertThat(data.get("contentDocumentId").asString()).isEqualTo("41");
        assertThat(data.get("sourceType").asString()).isEqualTo("MANUAL_EDIT");
        assertThat(data.get("createdAt").asString()).as("UTC, six digits").isEqualTo("2026-11-27T03:00:00.123456Z");
        assertThat(data.get("body").asString()).isEqualTo("첫 본문\n\n  둘째 줄 ");
        for (String internal : List.of("contentDocument", "compositionVersion", "aiJob", "document", "hibernateLazyInitializer")) {
            assertThat(data.has(internal)).as(internal).isFalse();
        }
    }

    /** W1-2-4: the confirmed pointer must name a version with confirmedAt; the other three combinations are normal. */
    @Test void confirmedVersionWithoutConfirmedAtIsRejectedOtherCombinationsAreNot() {
        History h = history();
        assertThat(ContentRevisionResponse.from(h.v3, h.document, null))
                .as("latest confirmed, has confirmedAt").satisfies(r -> {
                    assertThat(r.isLatestConfirmed()).isTrue();
                    assertThat(r.confirmedAt()).isNotNull();
                });
        assertThat(ContentRevisionResponse.from(h.v1, h.document, null))
                .as("past confirmed, has confirmedAt").satisfies(r -> {
                    assertThat(r.isLatestConfirmed()).isFalse();
                    assertThat(r.confirmedAt()).isNotNull();
                });
        assertThat(ContentRevisionResponse.from(h.v2, h.document, null))
                .as("never confirmed").satisfies(r -> {
                    assertThat(r.isLatestConfirmed()).isFalse();
                    assertThat(r.confirmedAt()).isNull();
                });

        ContentDocument document = document(DOCUMENT, 2);
        ContentRevision unstamped = manual(document, 101, 1, "제목", "본문", T0);
        document.moveCurrent(unstamped, T0);
        ReflectionTestUtils.setField(document, "confirmedRevisionId", 101L);   // pointer moved, confirmedAt missing
        assertThatIllegalStateException().as("isLatestConfirmed=true with confirmedAt=null")
                .isThrownBy(() -> ContentRevisionResponse.from(unstamped, document, null))
                .withMessageContaining("without confirmedAt");
    }

    // ---- EP-WR-08 / 10 responses ----------------------------------------------------------------------

    @Test void mutationShowsTheNewCurrentVersionAndKeepsTheConfirmedPointer() {
        ContentDocument document = document(DOCUMENT, 0);
        ContentRevision first = manual(document, 101, 1, "제목", "첫 본문", T0);
        document.moveCurrent(first, T0);
        version(document, 1);
        JsonNode created = json(ApiSuccess.of(mutation(document, first)));
        assertThat(names(created.get("data"))).containsExactly("document", "revision");
        assertThat(created.get("data").get("document").get("state").asString()).as("first write on EMPTY").isEqualTo("DRAFT");
        assertThat(created.get("data").get("document").get("version").asString()).isEqualTo("1");
        assertThat(created.get("data").get("revision").get("isCurrent").asBoolean()).isTrue();

        ContentRevision second = manual(document, 102, 2, "제목", "고친 본문", T1);
        document.moveCurrent(second, T1);
        version(document, 2);
        assertThat(json(mutation(document, second)).get("document").get("state").asString()).as("draft edited")
                .isEqualTo("DRAFT");

        document.confirmCurrent(second, T2);
        ContentRevision third = manual(document, 103, 3, "제목", "확정 뒤 수정", T3);
        document.moveCurrent(third, T3);
        version(document, 4);
        JsonNode after = json(mutation(document, third));
        assertThat(after.get("document").get("state").asString()).isEqualTo("DRAFT_WITH_CONFIRMED_VERSION");
        assertThat(after.get("document").get("currentRevisionId").asString()).isEqualTo("103");
        assertThat(after.get("document").get("confirmedRevisionId").asString()).as("confirmed pointer kept").isEqualTo("102");
        assertThat(after.get("revision").get("isLatestConfirmed").asBoolean()).isFalse();
        assertThat(after.get("revision").get("confirmedAt").isNull()).isTrue();
    }

    @Test void mutationRejectsPartsThatDoNotBelongTogether() {
        History h = history();
        ContentDocumentResponse mapped = ContentDocumentResponse.from(h.document, PRODUCT);
        assertThatIllegalStateException().as("not the current version")
                .isThrownBy(() -> new DocumentRevisionMutationResponse(mapped,
                        ContentRevisionResponse.from(h.v3, h.document, null)));
        ContentDocument other = document(DOCUMENT + 1, 1);
        ContentRevision foreign = manual(other, 200, 1, "제목", "다른 문서", T0);
        other.moveCurrent(foreign, T0);
        assertThatIllegalStateException().as("another document's version")
                .isThrownBy(() -> new DocumentRevisionMutationResponse(mapped,
                        ContentRevisionResponse.from(foreign, other, null)));

        ContentRevisionResponse current = ContentRevisionResponse.from(h.v4, h.document, null);
        ContentRevisionResponse forged = new ContentRevisionResponse(current.contentRevisionId(),
                current.contentDocumentId(), current.revisionNo(), current.title(), current.body(), current.sourceType(),
                null, null, current.createdAt(), true, true, null);
        assertThatIllegalStateException().as("confirmed flag without the pointer")
                .isThrownBy(() -> new DocumentRevisionMutationResponse(mapped, forged));
        assertThat(new DocumentRevisionMutationResponse(mapped, current).revision()).isSameAs(current);
    }

    /** EP-WR-10 answers DocumentDetail: first confirmation, re-confirmation of a newer text, repeated answer. */
    @Test void confirmationStatesFitTheExistingDocumentDetail() {
        ContentDocument document = document(DOCUMENT, 0);
        ContentRevision v1 = manual(document, 101, 1, "제목", "첫 본문", T0);
        document.moveCurrent(v1, T0);
        document.confirmCurrent(v1, T1);
        version(document, 2);
        DocumentDetailResponse first = detail(document, v1, v1);
        assertThat(first.document().state()).isEqualTo("CONFIRMED");
        assertThat(json(first).get("currentRevision")).isEqualTo(json(first).get("confirmedRevision"));
        assertThat(first.confirmedRevision().confirmedAt()).isEqualTo("2026-11-27T03:10:00.000000Z");

        assertThat(document.confirmCurrent(v1, T3)).as("repeat: entity changes nothing").isFalse();
        DocumentDetailResponse repeated = detail(document, v1, v1);
        assertThat(repeated).as("same answer again").isEqualTo(first);

        ContentRevision v2 = manual(document, 102, 2, "제목", "고친 본문", T2);
        document.moveCurrent(v2, T2);
        document.confirmCurrent(v2, T3);
        version(document, 4);
        DocumentDetailResponse reconfirmed = detail(document, v2, v2);
        assertThat(reconfirmed.document().confirmedRevisionId()).isEqualTo("102");
        ContentRevisionResponse old = ContentRevisionResponse.from(v1, document, null);
        assertThat(old.confirmedAt()).as("first confirmation time of v1 kept").isEqualTo("2026-11-27T03:10:00.000000Z");
        assertThat(old.isLatestConfirmed()).isFalse();
    }

    // ---- fixtures --------------------------------------------------------------------------------------

    /** v1 confirmed at T1, v2 never confirmed, v3 confirmed at T3 (latest), v4 current draft. */
    private record History(ContentDocument document, ContentRevision v1, ContentRevision v2, ContentRevision v3,
                           ContentRevision v4) {}

    private static History history() {
        ContentDocument document = document(DOCUMENT, 0);
        ContentRevision v1 = manual(document, 101, 1, "제목", "첫 본문\n\n  둘째 줄 ", T0);
        document.moveCurrent(v1, T0);
        document.confirmCurrent(v1, T1);
        ContentRevision v2 = manual(document, 102, 2, "제목", "확정하지 않은 수정", T1);
        document.moveCurrent(v2, T1);
        ContentRevision v3 = manual(document, 103, 3, "제목", "다시 확정", T2);
        document.moveCurrent(v3, T2);
        document.confirmCurrent(v3, T3);
        ContentRevision v4 = manual(document, 104, 4, "제목", "새 초안", T3);
        document.moveCurrent(v4, T3);
        version(document, 6);
        return new History(document, v1, v2, v3, v4);
    }

    private static PageResponse<ContentRevisionResponse> page(ContentDocument document, List<ContentRevision> items,
                                                              int page, int size, long total) {
        return PageResponse.from(new PageImpl<>(items, PageRequest.of(page, size), total),
                r -> ContentRevisionResponse.from(r, document, null));
    }

    private static DocumentRevisionMutationResponse mutation(ContentDocument document, ContentRevision revision) {
        return new DocumentRevisionMutationResponse(ContentDocumentResponse.from(document, PRODUCT),
                ContentRevisionResponse.from(revision, document, null));
    }

    private static DocumentDetailResponse detail(ContentDocument document, ContentRevision current,
                                                 ContentRevision confirmed) {
        return new DocumentDetailResponse(ContentDocumentResponse.from(document, PRODUCT),
                ContentRevisionResponse.from(current, document, null),
                ContentRevisionResponse.from(confirmed, document, null));
    }

    private static ContentDocument document(long id, long version) {
        CreatorProfile profile = instance(CreatorProfile.class);
        ReflectionTestUtils.setField(profile, "creatorProfileId", 1L);
        Product product = instance(Product.class);
        ReflectionTestUtils.setField(product, "productId", PRODUCT);
        ReflectionTestUtils.setField(product, "creatorProfile", profile);
        WorkProject work = new WorkProject(profile, WorkProject.WorkType.DETAIL_PAGE, product, "유기 그릇 상세페이지",
                "dto-revision-key-001", "a".repeat(64), T0);
        ReflectionTestUtils.setField(work, "workProjectId", 31L);
        ContentDocument document = ContentDocument.forProductDescription(work, product, T0);
        ReflectionTestUtils.setField(document, "contentDocumentId", id);
        version(document, version);
        return document;
    }

    /** The real MANUAL_EDIT factory; the ID is what the INSERT would assign. */
    private static ContentRevision manual(ContentDocument document, long id, int no, String title, String body, Instant at) {
        ContentRevision revision = ContentRevision.manualEdit(document, no, title, body, at);
        ReflectionTestUtils.setField(revision, "contentRevisionId", id);
        return revision;
    }

    /** The JPA {@code @Version} value after the flushes (one per pointer move). */
    private static void version(ContentDocument document, long version) {
        ReflectionTestUtils.setField(document, "version", version);
    }

    private RevisionCreateCommand create(String json) {
        return mapper.readValue(json, RevisionCreateRequest.class).toCommand();
    }

    private ConfirmRevisionCommand confirmBody(String json) {
        return mapper.readValue(json, ConfirmRevisionRequest.class).toCommand();
    }

    private String json(String version, String title, String body) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("expectedVersion", version);
        fields.put("title", title);
        fields.put("body", body);
        return mapper.writeValueAsString(fields);
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static List<String> names(JsonNode node) {
        return new ArrayList<>(node.propertyNames());
    }

    private static RevisionListQuery query(Map<String, String> values) {
        return RevisionListQuery.parse(params(values));
    }

    private static Map<String, String[]> params(Map<String, String> values) {
        Map<String, String[]> parameters = new HashMap<>();
        values.forEach((k, v) -> parameters.put(k, new String[] {v}));
        return parameters;
    }

    private static Object outcome(java.util.function.Supplier<Object> call) {
        try {
            return call.get();
        } catch (ApiException e) {
            return e.code() + " " + e.fieldErrors().stream().map(f -> f.field()).toList();
        }
    }

    private static ErrorCode code(Runnable call) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        return ((ApiException) thrown).code();
    }

    private static void assertFieldErrors(Runnable call, String... fields) {
        Throwable thrown = catchThrowable(call::run);
        assertThat(thrown).isInstanceOf(ApiException.class);
        ApiException error = (ApiException) thrown;
        assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(error.fieldErrors()).extracting(e -> e.field()).containsExactly(fields);
        assertThat(error.fieldErrors()).allSatisfy(e -> assertThat(e.code()).isEqualTo("VALIDATION_FAILED"));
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
