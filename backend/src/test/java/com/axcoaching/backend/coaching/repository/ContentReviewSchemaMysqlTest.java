package com.axcoaching.backend.coaching.repository;

import static com.axcoaching.backend.support.ReviewMysqlFixtures.ABSENT_ID;
import static com.axcoaching.backend.support.ReviewMysqlFixtures.STAMP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.axcoaching.backend.support.IsolatedMysqlInitializer;
import com.axcoaching.backend.support.ReviewMysqlFixtures;
import com.axcoaching.backend.support.ReviewMysqlTestSupport;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ContextConfiguration;

/** V9의 MySQL 메타데이터와 실제 JDBC 거절을 검사한다. 본문 일치·문서 소속 검증은 후속 서비스 범위다. */
@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class ContentReviewSchemaMysqlTest extends ReviewMysqlTestSupport {
    private static final String INSERT_REVIEW = """
            INSERT INTO content_review (content_revision_id, ai_job_id, summary, created_at) VALUES (?, ?, ?, ?)
            """;
    private static final String INSERT_SUGGESTION = """
            INSERT INTO content_review_suggestion (content_review_id, sequence_no, original_text, reason,
                replacement_text, start_offset, end_offset, decision, applied_revision_id, decided_at,
                version, created_at, updated_at)
            VALUES (?, ?, '첫 문장.', '명확한 설명', '대체 문장', ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private ReviewMysqlFixtures fixtures;
    private long product;
    private long source;
    private long applied;

    /** 각 제약을 하나씩 위반할 수 있도록 존재하는 원문·반영 버전을 먼저 만든다. */
    @BeforeEach
    void createRevisionParents() {
        fixtures = new ReviewMysqlFixtures(jdbc);
        var document = fixtures.document();
        product = document.productId();
        source = fixtures.revision(document.documentId(), 1, "MANUAL_EDIT");
        applied = fixtures.revision(document.documentId(), 2, "REVIEW_APPLIED");
    }

    /** 원문·작업 FK, 작업당 한 검토, 필수 값과 부모 삭제 제한을 DB가 검사한다. */
    @Test
    void reviewInsertRequiresParentsUniqueJobAndNonNullFields() {
        long job = fixtures.job(product, "CONTENT_REVIEW");
        long review = fixtures.review(source, job, STAMP);
        long unused = fixtures.job(product, "CONTENT_REVIEW");
        assertThat(jdbc.queryForMap("SELECT * FROM content_review WHERE content_review_id = ?", review))
                .containsEntry("content_revision_id", source).containsEntry("ai_job_id", job)
                .containsEntry("summary", "검토 요약").containsEntry("missing_information", null)
                .containsEntry("facts_to_verify", null);

        rejects(1452, "fk_content_review_revision", INSERT_REVIEW, ABSENT_ID, unused, "요약", STAMP);
        rejects(1452, "fk_content_review_ai_job", INSERT_REVIEW, source, ABSENT_ID, "요약", STAMP);
        rejects(1062, "uq_content_review_ai_job", INSERT_REVIEW, source, job, "다른 요약", STAMP);
        rejects(1048, "content_revision_id", INSERT_REVIEW, null, unused, "요약", STAMP);
        rejects(1048, "ai_job_id", INSERT_REVIEW, source, null, "요약", STAMP);
        rejects(1048, "summary", INSERT_REVIEW, source, unused, null, STAMP);
        rejects(1048, "created_at", INSERT_REVIEW, source, unused, "요약", null);
        rejects(1451, "fk_content_review_revision", "DELETE FROM content_revision WHERE content_revision_id = ?", source);
        rejects(1451, "fk_content_review_ai_job", "DELETE FROM ai_job WHERE ai_job_id = ?", job);
    }

    /** 유효한 세 순번과 세 결정은 저장되고 CHECK와 UNIQUE가 네 번째 제안을 막는다. */
    @Test
    void suggestionSlotsAndDefaultsArePerReview() {
        long review = newReview();
        long another = newReview();
        jdbc.update("""
                INSERT INTO content_review_suggestion (content_review_id, sequence_no, original_text, reason,
                    replacement_text, start_offset, end_offset, created_at, updated_at)
                VALUES (?, 1, '첫 문장.', '이유', '대체', 0, 5, ?, ?)
                """, review, STAMP, STAMP);
        fixtures.suggestion(review, 2, "DEFERRED", null);
        fixtures.suggestion(review, 3, "APPLIED", applied);
        fixtures.suggestion(another, 1, "PENDING", null);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT_WS(':', sequence_no, decision, version) FROM content_review_suggestion
                WHERE content_review_id = ? ORDER BY sequence_no
                """, String.class, review)).containsExactly("1:PENDING:0", "2:DEFERRED:0", "3:APPLIED:0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM content_review_suggestion WHERE sequence_no = 1", Long.class))
                .isEqualTo(2);
        rejectsSuggestion(3819, "sequence", another, 0, 0, 5, "PENDING", null, null, 0);
        rejectsSuggestion(3819, "sequence", another, 4, 0, 5, "PENDING", null, null, 0);
        rejects(1062, "uq_content_review_suggestion_review_no", INSERT_SUGGESTION,
                another, 1, 0, 5, "PENDING", null, null, 0, STAMP, STAMP);
        rejectsSuggestion(3819, "sequence", review, 4, 0, 5, "PENDING", null, null, 0);
    }

    /** 정상 자료를 기준으로 위치, 결정 대소문자, 시각, 버전 가운데 하나씩만 바꾼다. */
    @Test
    void suggestionChecksRejectInvalidOffsetsDecisionsAndVersions() {
        long review = newReview();
        rejectsSuggestion(3819, "offsets", review, 1, -1, 5, "PENDING", null, null, 0);
        rejectsSuggestion(3819, "offsets", review, 1, 5, 5, "PENDING", null, null, 0);
        rejectsSuggestion(3819, "offsets", review, 1, 5, 4, "PENDING", null, null, 0);
        rejectsInvalidDecision(review, "UNKNOWN", STAMP);
        rejectsInvalidDecision(review, "pending", null);
        rejectsSuggestion(3819, "version", review, 1, 0, 5, "PENDING", null, null, -1);
        rejectsSuggestion(3819, "decided_at", review, 1, 0, 5, "PENDING", null, STAMP, 0);
        rejectsSuggestion(3819, "decided_at", review, 1, 0, 5, "DEFERRED", null, null, 0);
        rejectsSuggestion(3819, "decided_at", review, 1, 0, 5, "APPLIED", applied, null, 0);
    }

    /** V9 FK의 삭제 보호와 결정·반영 버전 조합의 DB/Entity 경계를 확인한다. */
    @Test
    void suggestionForeignKeysProtectParentsWhileEntityOwnsDecisionRevisionPair() {
        long review = newReview();
        rejects(1452, "fk_content_review_suggestion_review", INSERT_SUGGESTION,
                ABSENT_ID, 1, 0, 5, "PENDING", null, null, 0, STAMP, STAMP);
        rejects(1452, "fk_content_review_suggestion_applied_revision", INSERT_SUGGESTION,
                review, 1, 0, 5, "APPLIED", ABSENT_ID, STAMP, 0, STAMP, STAMP);
        fixtures.suggestion(review, 1, "APPLIED", applied);
        rejects(1451, "fk_content_review_suggestion_review", "DELETE FROM content_review WHERE content_review_id = ?", review);
        rejects(1451, "fk_content_review_suggestion_applied_revision",
                "DELETE FROM content_revision WHERE content_revision_id = ?", applied);
        assertThat(jdbc.update(INSERT_SUGGESTION, review, 2, 0, 5, "APPLIED", null, STAMP, 0, STAMP, STAMP))
                .as("ERD 4.14: 반영 버전 ID 필수 조건은 Entity가 검사한다").isOne();
    }

    /** ERD의 정확한 컬럼 정의, 스토리지 엔진, 키 순서, 제약 이름과 참조 규칙을 비교한다. */
    @Test
    void metadataMatchesErD() {
        assertThat(columns("content_review")).containsExactly(
                "content_review_id:bigint:NO:-:auto_increment:-", "content_revision_id:bigint:NO:-::-",
                "ai_job_id:bigint:NO:-::-", "summary:text:NO:-::utf8mb4_0900_ai_ci",
                "missing_information:text:YES:-::utf8mb4_0900_ai_ci", "facts_to_verify:text:YES:-::utf8mb4_0900_ai_ci",
                "created_at:datetime(6):NO:-::-");
        assertThat(columns("content_review_suggestion")).containsExactly(
                "content_review_suggestion_id:bigint:NO:-:auto_increment:-", "content_review_id:bigint:NO:-::-",
                "sequence_no:int:NO:-::-", "original_text:text:NO:-::utf8mb4_0900_ai_ci",
                "reason:text:NO:-::utf8mb4_0900_ai_ci", "replacement_text:text:NO:-::utf8mb4_0900_ai_ci",
                "start_offset:int:NO:-::-", "end_offset:int:NO:-::-", "decision:varchar(20):NO:PENDING::ascii_bin",
                "applied_revision_id:bigint:YES:-::-", "decided_at:datetime(6):YES:-::-",
                "version:bigint:NO:0::-", "created_at:datetime(6):NO:-::-", "updated_at:datetime(6):NO:-::-");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(TABLE_NAME, ':', ENGINE, ':', TABLE_COLLATION) FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('content_review', 'content_review_suggestion')
                """, String.class)).containsExactlyInAnyOrder("content_review:InnoDB:utf8mb4_0900_ai_ci",
                "content_review_suggestion:InnoDB:utf8mb4_0900_ai_ci");
        assertThat(indexes("content_review")).containsExactlyInAnyOrder(
                "PRIMARY:0:content_review_id", "uq_content_review_ai_job:0:ai_job_id",
                "ix_content_review_revision_created:1:content_revision_id,created_at,content_review_id");
        assertThat(indexes("content_review_suggestion")).containsExactlyInAnyOrder(
                "PRIMARY:0:content_review_suggestion_id", "uq_content_review_suggestion_review_no:0:content_review_id,sequence_no",
                "ix_content_review_suggestion_applied:1:applied_revision_id");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(k.CONSTRAINT_NAME, ':', k.COLUMN_NAME, ':', k.REFERENCED_TABLE_NAME, '.',
                    k.REFERENCED_COLUMN_NAME, ':', r.DELETE_RULE, ':', r.UPDATE_RULE)
                FROM information_schema.KEY_COLUMN_USAGE k
                JOIN information_schema.REFERENTIAL_CONSTRAINTS r
                  ON r.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME = k.CONSTRAINT_NAME
                  AND r.TABLE_NAME = k.TABLE_NAME
                WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME IN ('content_review', 'content_review_suggestion')
                """, String.class)).containsExactlyInAnyOrder(
                "fk_content_review_revision:content_revision_id:content_revision.content_revision_id:RESTRICT:RESTRICT",
                "fk_content_review_ai_job:ai_job_id:ai_job.ai_job_id:RESTRICT:RESTRICT",
                "fk_content_review_suggestion_review:content_review_id:content_review.content_review_id:RESTRICT:RESTRICT",
                "fk_content_review_suggestion_applied_revision:applied_revision_id:content_revision.content_revision_id:RESTRICT:RESTRICT");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(CONSTRAINT_NAME, ':', ENFORCED) FROM information_schema.TABLE_CONSTRAINTS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('content_review', 'content_review_suggestion')
                  AND CONSTRAINT_TYPE = 'CHECK'
                """, String.class)).containsExactlyInAnyOrder("ck_content_review_suggestion_sequence:YES",
                "ck_content_review_suggestion_offsets:YES", "ck_content_review_suggestion_decision:YES",
                "ck_content_review_suggestion_version:YES", "ck_content_review_suggestion_decided_at:YES");
        String decisionCheck = jdbc.queryForObject("""
                SELECT CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS
                WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME = 'ck_content_review_suggestion_decision'
                """, String.class);
        assertThat(decisionCheck.replaceAll("[\\s`]", "").replace("\\'", "'")
                .replace("_ascii", "").replace("_utf8mb4", ""))
                .isEqualTo("(decisionin('PENDING','APPLIED','DEFERRED'))");
    }

    /** 정상 검토를 하나씩 만들어 잘못된 FK 또는 CHECK만 위반할 수 있게 한다. */
    private long newReview() {
        return fixtures.review(source, fixtures.job(product, "CONTENT_REVIEW"), STAMP);
    }

    /** 컬럼 순서와 DATETIME(6), NULL, 기본값, 생성 속성 및 정렬 규칙을 읽는다. */
    private List<String> columns(String table) {
        return jdbc.queryForList("""
                SELECT CONCAT(COLUMN_NAME, ':', COLUMN_TYPE, ':', IS_NULLABLE, ':', COALESCE(COLUMN_DEFAULT, '-'),
                    ':', EXTRA, ':', COALESCE(COLLATION_NAME, '-')) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION
                """, String.class, table);
    }

    /** PK·UNIQUE·조회 인덱스의 컬럼 순서를 실제 메타데이터로 읽는다. */
    private List<String> indexes(String table) {
        return jdbc.queryForList("""
                SELECT CONCAT(INDEX_NAME, ':', NON_UNIQUE, ':', GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX))
                FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?
                GROUP BY INDEX_NAME, NON_UNIQUE
                """, String.class, table);
    }

    /** 제안 INSERT의 값을 바꾸고 지정한 CHECK가 이 문장을 거절하는지 확인한다. */
    private void rejectsSuggestion(int code, String check, long review, int sequence, int start, int end,
                                   String decision, Long applied, String decidedAt, long version) {
        rejects(code, "ck_content_review_suggestion_" + check, INSERT_SUGGESTION,
                review, sequence, start, end, decision, applied, decidedAt, version, STAMP, STAMP);
    }

    /** 미정의 값은 두 CHECK를 동시에 위반한다. MySQL이 먼저 보고한 이름과 실제 오류 번호를 확인한다. */
    private void rejectsInvalidDecision(long review, String decision, String decidedAt) {
        assertThatThrownBy(() -> jdbc.update(INSERT_SUGGESTION, review, 1, 0, 5, decision, null, decidedAt, 0, STAMP, STAMP))
                .isInstanceOfSatisfying(DataAccessException.class, failure ->
                        assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, cause -> {
                            assertThat(cause.getErrorCode()).isEqualTo(3819);
                            assertThat(cause.getMessage()).containsAnyOf(
                                    "ck_content_review_suggestion_decision", "ck_content_review_suggestion_decided_at");
                        }));
    }

    /** Spring 예외뿐 아니라 드라이버 오류 번호와 위반한 제약·컬럼 이름을 확인한다. */
    private void rejects(int code, String constraint, String sql, Object... values) {
        assertThatThrownBy(() -> jdbc.update(sql, values)).isInstanceOfSatisfying(DataAccessException.class,
                failure -> assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, cause -> {
                    assertThat(cause.getErrorCode()).isEqualTo(code);
                    assertThat(cause.getMessage()).contains(constraint);
                }));
    }
}
