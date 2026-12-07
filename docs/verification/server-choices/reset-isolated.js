// 격리 MySQL(ax_coaching_isolated_test)의 행을 IsolatedRows.deleteAll과 같은 FK 순서로 비운다. 그 밖의 스키마면 아무것도 지우지 않고 멈춘다.
// 실행(backend 서버를 끈 상태): mysqlsh --js --uri "<TEST_DB_USERNAME>@127.0.0.1:3306/ax_coaching_isolated_test" --passwords-from-stdin --file reset-isolated.js
// 초기 행(프로필 ID 1, 문답 루트·답 5개·후보 항목 13개·정리 5개)은 서버를 다시 띄울 때 시작 초기화가 만든다.
const schema = session.runSql('SELECT DATABASE()').fetchOne()[0]
if (schema !== 'ax_coaching_isolated_test') throw new Error('refusing to delete rows outside the isolated test schema: ' + schema)
const statements = [
  // V9: 검토 제안은 검토와 반영 버전(content_revision)을, 검토는 원문 버전과 AI 작업을 RESTRICT FK로 참조한다.
  // 버전·AI 작업을 지우기 전에 제안 → 검토 순서로 먼저 지운다(IsolatedRows.deleteResults와 같은 순서).
  // 검토 AI 작업(CONTENT_REVIEW)은 product_id가 있어 아래 'ai_job WHERE product_id IS NOT NULL'에서 정리된다.
  'DELETE FROM work_composition_candidate',
  'DELETE FROM content_review_suggestion',
  'DELETE FROM content_review',
  'DELETE FROM onboarding_checkpoint',
  'UPDATE content_document SET current_revision_id = NULL, confirmed_revision_id = NULL',
  'DELETE FROM content_revision',
  'DELETE FROM content_document',
  'UPDATE choice_item SET selected_candidate_id = NULL, pending_ai_job_id = NULL',
  'DELETE FROM choice_candidate',
  'DELETE FROM choice_item',
  "DELETE FROM ai_job WHERE purpose IN ('ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM')",
  'DELETE FROM story_answer',
  'DELETE FROM onboarding_progress',
  'DELETE FROM work_project',
  'DELETE FROM product_image_original',
  'DELETE FROM product_image',
  'DELETE FROM ai_job WHERE product_id IS NOT NULL',
  'DELETE FROM product',
  'DELETE FROM creator_profile',
]
for (const sql of statements) session.runSql(sql)
println('reset ' + schema + ': ' + statements.length + ' statements')
