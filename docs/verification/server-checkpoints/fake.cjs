// ④ 정리·확정 — 모의 HTTP(실제 서버 아님). ③ fake에 D-CH-05, D-CP-01, D-CP-02를 API 계약(6.4·6.5, 8.4·8.5)대로 더한다.
// 정리 입력 해시는 단계 입력의 정규 JSON SHA-256(실서버의 서명 규칙과 같은 입력, 해시 값은 다름)이고 현재 해시·상태는 읽을 때마다 파생한다.
// 결과 버전은 출처별 직전 확정본과 본문이 같으면 새로 만들지 않는다(A→B→A는 새 버전). 다른 탭의 행동은 fake.state를 직접 바꿔 흉내 낸다.
const crypto = require('node:crypto')
const { createChoiceFake } = require('../server-choices/fake.cjs')

const time = '2026-11-25T01:00:00.000000Z'
const stages = ['ABOUT', 'START', 'BRAND', 'PRODUCTS', 'DESIGN']
const stageNames = { ABOUT: '작가님 소개', START: '처음 이야기', BRAND: '브랜드 정리', PRODUCTS: '상품·사진', DESIGN: '디자인' }
const sha = (value) => crypto.createHash('sha256').update(JSON.stringify(value)).digest('hex')
const bump = (row) => { row.version = String(BigInt(row.version) + 1n) }
const documentType = { BRAND_FIRST_DOCUMENT: 'BRAND_DOCUMENT', BRAND_DOCUMENT: 'BRAND_DOCUMENT', DESIGN_SYSTEM: 'DESIGN_ASSET' }

function createCheckpointFake() {
  const fake = createChoiceFake()
  const { state, fx } = fake
  const { control } = fx
  const documents = new Map() // resultSource → ResultVersion[]
  let nextResult = 700
  control.productsInput = []

  const items = (from, to) => state.choiceItems.slice(from, to)
  const inputs = {
    ABOUT: () => ['creatorName', 'workField', 'representativeWorks', 'productionMethod', 'workshopName', 'activityYears', 'region', 'referenceLink'].map((k) => state.profile[k] ?? null),
    START: () => [state.storyAnswers.map((a) => [a.answerText, a.detailText, a.skipped]), state.choiceItems[0].text],
    BRAND: () => items(1, 8).map((i) => [i.text, i.approved]),
    PRODUCTS: () => control.productsInput,
    DESIGN: () => items(8, 13).map((i) => [i.candidates.findIndex((c) => c.choiceCandidateId === i.selectedCandidateId), i.candidates.find((c) => c.choiceCandidateId === i.selectedCandidateId)?.title ?? '', i.text, i.approved]),
  }
  const sectionsOf = {
    ABOUT: () => [{ heading: '작가', body: [state.profile.creatorName, state.profile.workField].filter(Boolean).join(' · ') }, { heading: '공방', body: state.profile.workshopName ?? '' }],
    START: () => [...state.storyAnswers.map((a, i) => ({ heading: '이야기 ' + (i + 1), body: a.answerText ?? '' })), { heading: '첫 방향', body: state.choiceItems[0].text }],
    BRAND: () => items(1, 8).map((i, n) => ({ heading: '영역 ' + (n + 1), body: i.text })),
    PRODUCTS: () => [{ heading: '상품', body: '검증 상품' }],
    DESIGN: () => items(8, 13).map((i, n) => ({ heading: '항목 ' + (n + 1), body: i.text })),
  }

  // 단계 입력이 바뀌면 현재 해시·상태가 바뀐다(저장하지 않는 파생 값).
  control.beforeStatus = () => {
    state.checkpoints.forEach((row, n) => {
      row.currentInputHash = sha([stages[n], inputs[stages[n]]()])
      row.status = row.inputHash === null ? 'NOT_BUILT'
        : row.acceptedAt !== null ? (row.inputHash === row.currentInputHash ? 'ACCEPTED' : 'NEEDS_RECHECK')
          : row.inputHash === row.currentInputHash ? 'READY' : 'STALE'
    })
  }
  const settle = () => fake.derive()
  const stageRow = (key) => state.checkpoints[stages.indexOf(key)]
  const ready = (key) => { settle(); return state.status.stages[stages.indexOf(key)].ready }

  function record(source, title, body) {
    const list = documents.get(source) ?? []
    documents.set(source, list)
    const last = list[list.length - 1]
    if (last && last.body === body) return { version: last, created: false }
    const version = { resultId: String(nextResult++), documentId: String(800 + Object.keys(documentType).concat(stages.map((s) => 'CHECKPOINT_' + s)).indexOf(source)), resultSource: source,
      documentType: documentType[source] ?? 'STAGE_SUMMARY', title, version: list.length + 1, body, confirmedAt: time }
    list.push(version)
    return { version, created: true }
  }

  const meta = () => ({ requestId: 'req_cp_' + fake.log.length, replayed: false })
  const ok = (data) => ({ status: 200, json: { data, meta: meta() } })
  const fail = (status, code, message, details = {}, fieldErrors = []) => ({ status, json: { error: { code, message, fieldErrors, details }, meta: meta() } })
  const conflict = (row, type) => fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', { resourceType: type, currentVersion: row.version })
  const withoutInternal = (row) => ({ ...row })

  function approve(itemKey, body) {
    const i = fake.item(itemKey)
    if (!i) return fail(400, 'INVALID_REQUEST', '잘못된 항목이에요.')
    settle()
    if (control.prerequisiteFail === itemKey) return fail(422, 'PREREQUISITE_NOT_READY', '앞 단계를 먼저 마쳐 주세요.')
    if (i.selectedCandidateId === null) return fail(422, 'CHOICE_NOT_SELECTED', '고른 후보가 없어요.')
    const text = i.text
    const group = itemKey.split('_')[0]
    if (group === 'BRAND' ? text.trim().length < 5 : !text.trim()) return fail(422, 'VALIDATION_FAILED', '확정할 문장을 확인해 주세요.', {}, [{ field: 'text', code: 'VALIDATION_FAILED', message: '확정할 문장을 확인해 주세요.' }])
    if (body?.expectedVersion !== i.version) return conflict(i, 'CHOICE_ITEM')
    const results = []
    if (i.approvedAt !== null) return ok({ choiceItem: viewOf(i), results })
    i.approvedAt = time
    bump(i)
    settle()
    const name = state.profile.workshopName || '우리 공방'
    if (group === 'DIRECTION') {
      const r = record('BRAND_FIRST_DOCUMENT', name + ' 첫 브랜드 문서', text)
      if (r.created) results.push(r.version)
    } else if (group === 'BRAND' && items(1, 8).every((x) => x.approved)) {
      const r = record('BRAND_DOCUMENT', name + ' 브랜드 문서', items(1, 8).map((x, n) => '영역 ' + (n + 1) + '\n' + x.text).join('\n\n'))
      if (r.created) results.push(r.version)
    } else if (group === 'DESIGN' && items(8, 13).every((x) => x.approved)) {
      const r = record('DESIGN_SYSTEM', name + ' 디자인 자산', items(8, 13).map((x, n) => '항목 ' + (n + 1) + '\n' + x.text).join('\n\n'))
      if (r.created) results.push(r.version)
    }
    return ok({ choiceItem: viewOf(i), results })
  }
  const viewOf = (i) => fake.onboarding().choiceItems.find((x) => x.itemKey === i.itemKey)

  function build(key) {
    settle()
    if (!ready(key)) return fail(422, 'STAGE_NOT_READY', '이 단계가 아직 준비되지 않았어요.')
    const row = stageRow(key)
    if (row.inputHash !== row.currentInputHash) {
      Object.assign(row, { sections: sectionsOf[key](), inputHash: row.currentInputHash, builtAt: time, acceptedAt: null, acceptedResultId: null })
      bump(row)
      settle()
    }
    return ok({ checkpoint: withoutInternal(row), result: null })
  }

  function accept(key, body) {
    settle()
    const row = stageRow(key)
    if (typeof body?.expectedVersion !== 'string' || !/^[0-9a-f]{64}$/.test(body?.inputHash ?? '')) return fail(422, 'VALIDATION_FAILED', '요청을 확인해 주세요.')
    if (row.inputHash === null) return fail(409, 'CHECKPOINT_NOT_BUILT', '정리가 아직 없어요.')
    const same = body.inputHash === row.inputHash && row.inputHash === row.currentInputHash
    const source = 'CHECKPOINT_' + key
    if (row.acceptedAt !== null && same) return ok({ checkpoint: withoutInternal(row), result: documents.get(source).find((r) => r.resultId === row.acceptedResultId) })
    if (body.expectedVersion !== row.version) return conflict(row, 'CHECKPOINT')
    if (!same) return fail(409, 'CHECKPOINT_INPUT_CHANGED', '정리를 만든 뒤 입력이 바뀌었어요.')
    if (!ready(key)) return fail(422, 'STAGE_NOT_READY', '이 단계가 아직 준비되지 않았어요.')
    const body0 = row.sections.map((s) => s.heading + '\n' + s.body).join('\n\n')
    const { version } = record(source, stageNames[key] + ' 정리 문서', body0)
    Object.assign(row, { acceptedAt: time, acceptedResultId: version.resultId })
    bump(row)
    settle()
    return ok({ checkpoint: withoutInternal(row), result: version })
  }

  function handleMine(method, pathname, body) {
    const choice = pathname.match(/^\/api\/onboarding\/choice-items\/([A-Z_]+)\/approval$/)
    if (choice && method === 'POST') return approve(choice[1], body)
    const cp = pathname.match(/^\/api\/onboarding\/checkpoints\/([A-Z]+)\/(build|acceptance)$/)
    if (cp && method === 'POST') {
      if (!stages.includes(cp[1])) return fail(400, 'INVALID_REQUEST', '잘못된 단계예요.')
      return cp[2] === 'build' ? build(cp[1]) : accept(cp[1], body)
    }
    return null
  }

  async function route(route) {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const method = request.method()
    if (!/\/approval$|\/checkpoints\//.test(pathname)) return fake.route(route)
    const text = request.postData()
    const body = text ? JSON.parse(text) : undefined
    const entry = { method, pathname, body, bodyText: text ?? null, at: Date.now() }
    fake.log.push(entry)
    const name = method + ' ' + pathname
    const apply = () => handleMine(method, pathname, body)
    const hook = fake.hooks[name]
    if (hook) {
      const handled = await hook({ route, body, apply, entry })
      if (handled) return
    }
    const result = apply() ?? fail(404, 'RESOURCE_NOT_FOUND', '없는 경로예요.')
    entry.status = result.status
    await route.fulfill({ status: result.status, json: result.json })
  }

  return { ...fake, route, documents, stageRow, accept, build, approve, handleMine, settle, stages }
}

module.exports = { createCheckpointFake }
