package com.axcoaching.backend.support;

import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

/** W1 문서와 V9 검토의 정상 FK 그래프를 만드는 격리 MySQL 테스트 자료다. */
public final class ReviewMysqlFixtures {
    public static final String STAMP = "2026-11-30 04:00:00.123456";
    public static final Instant AT = Instant.parse("2026-11-30T04:00:00.123456Z");
    public static final long ABSENT_ID = Long.MAX_VALUE;

    /** 상품·제작 작업·소개글의 연결된 PK다. */
    public record Document(long productId, long workId, long documentId) {}

    private final JdbcTemplate jdbc;

    /** 호출자가 안전성을 확인한 테스트용 연결로 fixture를 저장한다. */
    public ReviewMysqlFixtures(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 시작 초기화가 만든 프로필 1에 상품과 제작 작업을 연결한다. */
    public Document document() {
        long product = insert("""
                INSERT INTO product (creator_profile_id, name, material, price, creation_idempotency_key,
                    creation_request_hash, created_at, updated_at)
                VALUES (1, '유기 그릇', '놋쇠', 38000, ?, REPEAT('a', 64), ?, ?)
                """, key(), STAMP, STAMP);
        long work = insert("""
                INSERT INTO work_project (creator_profile_id, work_type, title, product_id,
                    creation_idempotency_key, creation_request_hash, created_at, updated_at)
                VALUES (1, 'DETAIL_PAGE', '유기 그릇 상세페이지', ?, ?, REPEAT('b', 64), ?, ?)
                """, product, key(), STAMP, STAMP);
        return new Document(product, work, document(product, work));
    }

    /** 기존 상품과 작업을 소유하는 W1 소개글을 만든다. */
    public long document(long product, long work) {
        return insert("""
                INSERT INTO content_document (creator_profile_id, product_id, work_project_id, document_type,
                    created_at, updated_at)
                VALUES (1, ?, ?, 'PRODUCT_DESCRIPTION', ?, ?)
                """, product, work, STAMP, STAMP);
    }

    /** 호출자가 지정한 원문 또는 반영 버전을 현재·확정 포인터 없이 저장한다. */
    public long revision(long document, int number, String source) {
        return insert("""
                INSERT INTO content_revision (content_document_id, revision_no, title, body, source_type, created_at)
                VALUES (?, ?, '유기 그릇', '첫 문장. 두 번째 문장. 세 번째 문장.', ?, ?)
                """, document, number, source, STAMP);
    }

    /** DB에만 성공한 mock 작업을 기록해 실제 제공자 호출 없이 결과의 부모를 마련한다. */
    public long job(long product, String purpose) {
        return insert("""
                INSERT INTO ai_job (product_id, purpose, idempotency_key, request_hash, input_snapshot,
                    prompt_version, provider, model_name, status, started_at, finished_at, created_at, updated_at)
                VALUES (?, ?, ?, REPEAT('c', 64), '{}', 'v1', 'mock', 'test', 'SUCCEEDED', ?, ?, ?, ?)
                """, product, purpose, key(), STAMP, STAMP, STAMP, STAMP);
    }

    /** 성공한 검토 작업마다 원문 버전을 가리키는 결과 하나를 저장한다. */
    public long review(long revision, long job, String at) {
        return insert("""
                INSERT INTO content_review (content_revision_id, ai_job_id, summary, created_at)
                VALUES (?, ?, '검토 요약', ?)
                """, revision, job, at);
    }

    /** 유효한 상태와 참조를 갖는 제안을 만든다. 제약 위반 사례는 각 테스트에서 별도 SQL로 실행한다. */
    public long suggestion(long review, int sequence, String decision, Long appliedRevision) {
        String[] originals = {"첫 문장.", "두 번째 문장.", "세 번째 문장."};
        int[] offsets = {0, 6, 15};
        String original = originals[sequence - 1];
        int start = offsets[sequence - 1];
        return insert("""
                INSERT INTO content_review_suggestion (content_review_id, sequence_no, original_text, reason,
                    replacement_text, start_offset, end_offset, decision, applied_revision_id, decided_at,
                    created_at, updated_at)
                VALUES (?, ?, ?, '수정 이유', '대체 문장', ?, ?, ?, ?, ?, ?, ?)
                """, review, sequence, original, start, start + original.length(), decision, appliedRevision,
                "PENDING".equals(decision) ? null : STAMP, STAMP, STAMP);
    }

    /** 커넥션이 달라져도 같은 INSERT가 반환한 PK를 사용한다. */
    public long insert(String sql, Object... values) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    /** 테스트의 서로 다른 부모 행을 생성할 때 사용하는 멱등 키다. */
    private static String key() {
        return UUID.randomUUID().toString();
    }
}
