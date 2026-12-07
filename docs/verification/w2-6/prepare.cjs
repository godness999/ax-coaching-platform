// W2-6 1단계(준비, AI_PROVIDER=mock 서버): 실제 BAZE 검토 전에 계정·문답·작업·문서·기존 확정본(v1)을 만든다.
// 문답 fixture는 후보 생성(AI 작업)을 쓰므로 반드시 mock 서버에서 실행한다. 실제 외부 AI 호출은 없다.
// 서버·Vite 실행 절차는 ../auth-frontend/lib.cjs 머리말(격리 스키마 ax_coaching_auth_isolated_test)과 같다.
//   PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<git 제외 폴더> node prepare.cjs --isolated
// 결과(로그인 ID·작업·문서·v1 ID)를 OUT/state.json에 남긴다. 다음 단계(live-baze-review.cjs)는 baze 서버로 바꿔 실행한다.
const path = require('node:path')
const fs = require('node:fs')
const { assert, launch, open, harness, dbRows, uniq, signUpThroughUi, logInThroughUi } = require('../auth-frontend/lib.cjs')
const { completeOnboarding, key } = require('../auth-frontend/onboarding-fixture.cjs')

const OUT = process.env.OUT || path.join(__dirname, 'out')
fs.mkdirSync(OUT, { recursive: true })

const TITLE = '놋쇠 방짜 그릇 소개'
// 기존 확정본(v1): 짧고 사실만 담은 글. 검토 대상(v2)은 다음 단계에서 화면 편집 칸에 입력해 저장한다.
const V1_BODY = '놋쇠를 두드려 만든 방짜 그릇이에요. 가격은 38,000원이에요.'

;(async () => {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const browser = await launch()
  const { page, log } = await open(browser, 'w2-6-prepare')
  const loginId = uniq('w26')
  await signUpThroughUi(page, loginId)
  await logInThroughUi(page, loginId)
  const H = harness(page)
  const done = await completeOnboarding(H, { creatorName: '시험 작가', workshopName: 'W2-6 시험 공방', productName: '방짜 유기 그릇' })
  let work = await H.ok('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId: done.primaryProductId, title: 'W2-6 실제 검토 시험' }, { 'Idempotency-Key': key() })
  const workId = work.workProjectId
  work = await H.ok('PATCH', '/api/work-projects/' + workId, { expectedVersion: work.version, context: '선물할 그릇을 찾는 분께 소개하고 싶어요.', concept: '소재 → 만드는 과정 → 쓰는 법', step: 3 })
  const prepared = await H.ok('POST', '/api/work-projects/' + workId + '/document')
  const docId = prepared.document.contentDocumentId
  const v1 = await H.ok('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: prepared.document.version, title: TITLE, body: V1_BODY })
  const v1Id = v1.revision.contentRevisionId
  await H.ok('PUT', '/api/documents/' + docId + '/confirmation', { expectedVersion: v1.document.version, contentRevisionId: v1Id })
  const doc = dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(docId))[0]
  assert.deepEqual(doc, { cur: Number(v1Id), conf: Number(v1Id), version: Number(v1.document.version) + 1 })
  const unfinished = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE status IN ('PENDING','RUNNING')")[0].n
  assert.equal(unfinished, 0, 'no unfinished AI jobs before switching the server to baze')
  const state = { loginId, workId, docId, v1Id, productId: done.primaryProductId, title: TITLE, v1Body: V1_BODY }
  fs.writeFileSync(path.join(OUT, 'state.json'), JSON.stringify(state, null, 2))
  assert.deepEqual(log.pageErrors, [])
  console.log('PASS 준비: 가입·로그인(화면) → 문답 완료(mock) → 작업·문서 → v1 저장·확정(기존 확정본), 미완료 AI 작업 0 → ' + JSON.stringify(state))
  await browser.close()
})().catch((error) => {
  console.error(error)
  process.exit(1)
})
