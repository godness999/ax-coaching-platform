// ③ 후보·AI 작업 — 모의 HTTP(실제 서버 아님). ② fake(D-ON-01/02, D-PF, D-ST)에 D-CH-02~04, D-AI-01·02를 API 계약대로 더한다.
// 작업 진행은 검증 스크립트가 직접 움직인다(run/finish/fail). 결과 적용 조건(API 4.2): pending이 이 작업, 항목 version이 접수 때와 같음,
// 근거(이야기 답·공방 이름) 그대로. 하나라도 깨지면 FAILED/SOURCE_CHANGED. 취소 요청이 있으면 CANCELLED. 성공이 아닌 종료는 pending을 비우고 version을 올린다.
const { createFake } = require('../server-writes/fake.cjs')

const time = '2026-11-25T00:00:00.000000Z'
const bump = (row) => { row.version = String(BigInt(row.version) + 1n) }
const purposeOf = (key) => ({ DIRECTION: 'ONBOARDING_DIRECTION', BRAND: 'BRAND_LAYER', DESIGN: 'DESIGN_ITEM' })[key.split('_')[0]]
const terminal = (s) => ['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(s)

function createChoiceFake() {
  const base = createFake()
  const { state } = base
  const jobs = new Map()
  const keys = new Map()
  const bundles = new Map() // candidateId → { itemKey, generationNo }
  let nextJob = 500
  let nextCandidate = 9000
  const control = { rateLimitNext: 0, prerequisiteFail: null, productsReady: false }
  const meta = (replayed = false) => ({ requestId: 'req_choice_' + base.log.length, replayed })
  const ok = (data, status = 200, replayed = false) => ({ status, json: { data, meta: meta(replayed) } })
  const fail = (status, code, message, details = {}, fieldErrors = []) => ({ status, json: { error: { code, message, fieldErrors, details }, meta: meta() } })
  const item = (key) => state.choiceItems.find((i) => i.itemKey === key)
  const basis = () => JSON.stringify([state.storyAnswers.map((a) => [a.answerText, a.detailText, a.skipped]), state.profile.workshopName])

  function derive() {
    for (const i of state.choiceItems) {
      const selected = i.candidates.find((c) => c.choiceCandidateId === i.selectedCandidateId)
      i.text = selected ? (selected.editedText ?? selected.originalText) : ''
      i.approved = i.approvedAt !== null
      i.candidatesStale = i.basis !== undefined && i.basis !== basis()
    }
    base.derive()
    control.beforeStatus?.() // ④ 정리 fake: 입력 해시·정리 상태를 단계 판정(status) 전에 맞춘다
    const brand = state.choiceItems.slice(1, 8).every((i) => i.approved && i.text.trim().length >= 5)
    const design = state.choiceItems.slice(8).every((i) => i.approved && i.text.trim())
    const ready = [state.status.stages[0].ready, state.status.stages[1].ready, brand, control.productsReady, design]
    state.status.stages.forEach((s, n) => { s.ready = ready[n]; s.checkpointStatus = state.checkpoints[n].status })
    const first = state.status.stages.find((s) => !s.ready || s.checkpointStatus !== 'ACCEPTED')
    state.status.complete = !first
    state.status.firstBlocked = first ? { stageKey: first.stageKey, reason: first.ready ? 'NOT_ACCEPTED' : 'NOT_READY' } : null
  }
  const view = (i) => { derive(); const { basis: _b, ...rest } = i; return rest }
  const onboarding = () => { derive(); return { ...state, choiceItems: state.choiceItems.map(view) } }

  function jobDto(job) {
    const { snapshot: _s, key: _k, hash: _h, itemKey: _i, expectedItemVersion: _e, ...dto } = job
    return { ...dto, pollAfterMs: terminal(job.status) ? 0 : 2000 }
  }
  const accepted = (job, replayed) => ({ aiJobId: job.aiJobId, purpose: job.purpose, status: job.status, statusUrl: '/api/ai-jobs/' + job.aiJobId,
    pollAfterMs: terminal(job.status) ? 0 : 2000, replayed })

  function release(job) {
    const i = item(job.itemKey)
    if (i.pendingAiJobId === job.aiJobId) { i.pendingAiJobId = null; bump(i) }
  }
  function end(job, status, errorCode = null) {
    Object.assign(job, { status, errorCode, errorMessage: errorCode ? '모의 오류' : null, finishedAt: time })
    bump(job)
    if (status !== 'SUCCEEDED') release(job)
  }

  function createJob(itemKey, key, hash, i) {
    const job = { aiJobId: String(nextJob++), productId: null, purpose: purposeOf(itemKey), status: 'PENDING', simulated: true, modelName: 'depth-template-v1',
      errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: null, finishedAt: null, inputTokens: null, outputTokens: null, result: null,
      sourceChanged: false, version: '0', createdAt: time, updatedAt: time, key, hash, itemKey, expectedItemVersion: null, snapshot: basis() }
    jobs.set(job.aiJobId, job)
    keys.set(key, job.aiJobId)
    i.pendingAiJobId = job.aiJobId
    bump(i)
    job.expectedItemVersion = i.version
    return job
  }

  const fx = {
    // 다른 탭이 한 일처럼 서버 상태만 바꾼다(브라우저 자료 갱신 없음).
    run(id) { const job = jobs.get(id); job.status = 'RUNNING'; job.startedAt = time; bump(job) },
    finish(id) {
      const job = jobs.get(id)
      if (job.cancelRequestedAt) return end(job, 'CANCELLED')
      const i = item(job.itemKey)
      if (i.pendingAiJobId !== job.aiJobId || i.version !== job.expectedItemVersion || basis() !== job.snapshot) return end(job, 'FAILED', 'SOURCE_CHANGED')
      fx.applyBundle(job.itemKey, job.aiJobId)
      i.pendingAiJobId = null
      Object.assign(job, { status: 'SUCCEEDED', finishedAt: time, result: { type: 'CHOICE_CANDIDATES', resourceIds: { choiceItemId: i.choiceItemId, generationNo: i.generationNo }, url: '/api/onboarding' } })
      bump(job)
    },
    fail(id, code) { end(jobs.get(id), 'FAILED', code) },
    // 새 묶음(후보 3개)을 적용한다: 선택·확정이 비워진다.
    applyBundle(itemKey, by = 'fixture') {
      const i = item(itemKey)
      const generationNo = (i.generationNo ?? 0) + 1
      i.candidates = [0, 1, 2].map((no) => {
        const id = String(nextCandidate++)
        bundles.set(id, { itemKey, generationNo })
        return { choiceCandidateId: id, candidateNo: no, title: `${itemKey} ${generationNo}묶음 방향 ${no + 1}`, summary: '검증 후보 설명', originalText: `${itemKey} ${generationNo}묶음 원문 ${no + 1}`,
          editedText: null, reason: '검증 이유 ' + (no + 1), evidenceText: '검증 근거', attributes: itemKey === 'DESIGN_PALETTE' ? { swatches: ['#818E88', '#30302C', '#000C00', '#FFFFFF'] } : null,
          editedAt: null, createdAt: time }
      })
      Object.assign(i, { generationNo, selectedCandidateId: null, approvedAt: null, basis: basis(), ai: by })
      bump(i)
    },
    // 다른 탭이 이 항목을 고치거나 고른 것처럼 version만 올린다.
    touch(itemKey) { bump(item(itemKey)) },
    approve(itemKey) {
      const i = item(itemKey)
      if (!i.candidates.length) fx.applyBundle(itemKey)
      if (!i.selectedCandidateId) i.selectedCandidateId = i.candidates[0].choiceCandidateId
      i.approvedAt = time
      bump(i)
    },
    jobs, keys, control,
  }

  function handle(method, pathname, body, headers) {
    if (method === 'GET' && pathname === '/api/onboarding') return ok(onboarding())
    const gen = pathname.match(/^\/api\/onboarding\/choice-items\/([A-Z_]+)\/generations$/)
    if (gen && method === 'POST') {
      const i = item(gen[1])
      if (!i) return fail(400, 'INVALID_REQUEST', '잘못된 항목이에요.')
      const key = headers['idempotency-key']
      if (!/^[A-Za-z0-9_-]{16,64}$/.test(key ?? '')) return fail(400, 'INVALID_REQUEST', '멱등 키가 필요해요.')
      const hash = JSON.stringify({ path: pathname, body: { expectedVersion: body?.expectedVersion } })
      if (keys.has(key)) {
        const job = jobs.get(keys.get(key))
        if (job.hash !== hash) return fail(409, 'IDEMPOTENCY_KEY_REUSED', '같은 키로 다른 요청을 보냈어요.')
        return ok(accepted(job, true), 202, true)
      }
      if (body?.expectedVersion !== i.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', { resourceType: 'CHOICE_ITEM', currentVersion: i.version })
      if (i.pendingAiJobId) return fail(409, 'AI_JOB_IN_PROGRESS', '이미 준비 중인 작업이 있어요.', { aiJobId: i.pendingAiJobId })
      if (control.prerequisiteFail === gen[1]) return fail(422, 'PREREQUISITE_NOT_READY', '앞 단계를 먼저 마쳐 주세요.')
      if (control.rateLimitNext) {
        const wait = control.rateLimitNext
        control.rateLimitNext = 0
        return { ...fail(429, 'AI_RATE_LIMITED', '잠시 뒤 다시 요청해 주세요.', { retryAfterSeconds: String(wait) }), headers: { 'Retry-After': String(wait) } }
      }
      return ok(accepted(createJob(gen[1], key, hash, i), false), 202)
    }
    const sel = pathname.match(/^\/api\/onboarding\/choice-items\/([A-Z_]+)\/(selection|candidates\/(\d+)\/edit)$/)
    if (sel && method === 'PUT') {
      const i = item(sel[1])
      const candidateId = sel[3] ?? body?.candidateId
      const owner = bundles.get(candidateId)
      if (!owner || owner.itemKey !== i.itemKey) return fail(404, 'RESOURCE_NOT_FOUND', '후보가 없어요.')
      if (body?.expectedVersion !== i.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', { resourceType: 'CHOICE_ITEM', currentVersion: i.version })
      if (owner.generationNo !== i.generationNo) return fail(409, 'CANDIDATE_NOT_CURRENT', '지금 보이는 후보가 아니에요.')
      if (sel[2] === 'selection') {
        if (i.selectedCandidateId !== candidateId) { i.selectedCandidateId = candidateId; i.approvedAt = null; bump(i) }
      } else {
        if (typeof body.editedText !== 'string' || body.editedText.length > 5000) return fail(422, 'VALIDATION_FAILED', '편집문을 확인해 주세요.', {}, [{ field: 'editedText', code: 'VALIDATION_FAILED', message: '0~5,000자 문자열이어야 해요.' }])
        if (i.selectedCandidateId !== candidateId) return fail(422, 'CANDIDATE_NOT_SELECTED', '고른 후보만 고칠 수 있어요.')
        const c = i.candidates.find((x) => x.choiceCandidateId === candidateId)
        if (c.editedText !== body.editedText) { c.editedText = body.editedText; c.editedAt = time; i.approvedAt = null; bump(i) }
      }
      return ok({ choiceItem: view(i), results: [] })
    }
    const job = pathname.match(/^\/api\/ai-jobs\/(\d+)(\/cancellation)?$/)
    if (job) {
      const j = jobs.get(job[1])
      if (!j) return fail(404, 'RESOURCE_NOT_FOUND', '작업이 없어요.')
      if (method === 'GET' && !job[2]) return ok(jobDto(j))
      if (method === 'POST' && job[2]) {
        if (j.status === 'PENDING') end(j, 'CANCELLED')
        else if (j.status === 'RUNNING' && !j.cancelRequestedAt) { j.cancelRequestedAt = time; bump(j); release(j) }
        return ok(jobDto(j))
      }
    }
    return null
  }

  // 모든 /api 요청을 기록하고, 이름별 hook으로 한 응답을 늦추거나 끊거나 바꿀 수 있다(② fake와 같은 방식).
  async function route(route) {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const method = request.method()
    const body = request.postData() ? JSON.parse(request.postData()) : undefined
    const headers = request.headers()
    const entry = { method, pathname, body, key: headers['idempotency-key'], at: Date.now() }
    const name = method + ' ' + pathname
    const apply = () => handle(method, pathname, body, headers)
    const hook = base.hooks[name] ?? base.hooks[name.replace(/\/\d+(\/|$)/g, '/:id$1')]
    const local = pathname === '/api/onboarding' || /choice-items|ai-jobs/.test(pathname)
    if (!local) return base.route(route)
    base.log.push(entry)
    if (hook) {
      const handled = await hook({ route, body, apply, entry })
      if (handled) return
    }
    const result = apply() ?? fail(404, 'RESOURCE_NOT_FOUND', '없는 경로예요.')
    entry.status = result.status
    await route.fulfill({ status: result.status, json: result.json, headers: result.headers })
  }

  return { ...base, route, derive, fx, item, onboarding, handle }
}

module.exports = { createChoiceFake }
