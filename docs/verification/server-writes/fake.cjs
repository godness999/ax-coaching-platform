// In-browser fake of the A-part write contract used by verify.cjs (mock HTTP, not the real server).
// Implements only D-ON-01/02, D-PF-01/02 and D-ST-01~03 with API 3.5 version rules: version check before
// no-op, a real change bumps version by 1, blank text becomes null, DIRECTION approval is released by a story change.
const fixture = require('../server-entry/fixture.cjs')

const FOLLOWUP = {
  ORIGIN: '처음 작업을 배웠던 때나 첫 작품을 만들었던 장면이 떠오르시나요?',
  PRINCIPLE: '재료를 고르거나 마무리할 때 특히 신경 쓰는 부분이 있나요?',
  CUSTOMER: '아직 고객을 만나기 전이라면, 누구에게 선물하고 싶은 작품인지 떠올려보셔도 좋아요.',
}
const blankToNull = (v) => typeof v === 'string' && v.trim() === '' ? null : v
const bump = (row) => { row.version = String(BigInt(row.version) + 1n) }

function createFake() {
  const state = fixture().data
  const log = []
  // hooks[name] = async ({ route, body, apply }) => handled? Lets a test delay, drop or replace one response.
  const hooks = {}
  const meta = () => ({ requestId: 'req_fake_' + log.length, replayed: false })
  const ok = (data) => ({ status: 200, json: { data, meta: meta() } })
  const fail = (status, code, message, fieldErrors = [], details = {}) => ({ status, json: { error: { code, message, fieldErrors, details }, meta: meta() } })
  const conflict = (row, type) => fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요. 최신 내용을 확인해 주세요.', [], { resourceType: type, currentVersion: row.version })

  function valid(a) {
    if (a.answerText === null) return false
    return a.questionKey === 'MONTHLY_GOAL' ? /^[1-9][0-9]{0,5}$/.test(a.answerText) : a.answerText.trim().length >= 5
  }
  const summaryOf = (a) => [a.answerText, a.detailText].filter((v) => v !== null && v !== '').join('\n').trim()
  function derive() {
    for (const a of state.storyAnswers) {
      a.valid = valid(a)
      a.summaryCurrent = a.summaryText !== null && a.valid && a.summaryText === summaryOf(a)
    }
    const p = state.profile
    const direction = state.choiceItems[0]
    const ready = [!!(p.creatorName?.trim() && p.workField?.trim()), direction.approved && !!direction.text.trim(), false, false, false]
    state.status.stages.forEach((s, i) => { s.ready = ready[i]; s.checkpointStatus = state.checkpoints[i].status })
    const first = state.status.stages.find((s) => !s.ready || s.checkpointStatus !== 'ACCEPTED')
    state.status.complete = !first
    state.status.firstBlocked = first ? { stageKey: first.stageKey, reason: first.ready ? 'NOT_ACCEPTED' : 'NOT_READY' } : null
  }

  function handle(method, pathname, body) {
    if (method === 'GET' && pathname === '/api/onboarding') { derive(); return ok(state) }
    if (method === 'GET' && pathname === '/api/creator-profile') return ok(state.profile)
    if (method === 'PATCH' && pathname === '/api/creator-profile') {
      const p = state.profile
      const keys = Object.keys(body).filter((k) => k !== 'expectedVersion')
      const errors = []
      if (body.activityYears !== undefined && body.activityYears !== null && !(body.activityYears >= 1 && body.activityYears <= 99)) errors.push({ field: 'activityYears', code: 'VALIDATION_FAILED', message: '1~99 사이의 정수로 입력해 주세요.' })
      if (typeof body.workshopName === 'string' && body.workshopName.length > 150) errors.push({ field: 'workshopName', code: 'VALIDATION_FAILED', message: '150자 이하로 입력해 주세요.' })
      if (errors.length) return fail(422, 'VALIDATION_FAILED', '입력값을 확인해 주세요.', errors)
      if (!keys.length) return fail(422, 'EMPTY_PATCH', '바꿀 항목이 없어요.')
      if (body.expectedVersion !== p.version) return conflict(p, 'CREATOR_PROFILE')
      let changed = false
      for (const k of keys) {
        const v = k === 'activityYears' ? body[k] : blankToNull(body[k])
        if (!Object.is(p[k], v)) { p[k] = v; changed = true }
      }
      if (changed) bump(p)
      return ok(p)
    }
    const story = pathname.match(/^\/api\/onboarding\/story-answers\/([A-Z_]+)(\/summary|\/followup)?$/)
    if (story) {
      const a = state.storyAnswers.find((x) => x.questionKey === story[1])
      if (!a) return fail(400, 'INVALID_REQUEST', '잘못된 질문이에요.')
      if (method === 'PATCH' && !story[2]) {
        if (body.expectedVersion !== a.version) return conflict(a, 'STORY_ANSWER')
        let changed = false
        for (const k of ['answerText', 'detailText', 'skipped']) {
          if (body[k] === undefined) continue
          const v = k === 'skipped' ? body[k] : blankToNull(body[k])
          if (!Object.is(a[k], v)) { a[k] = v; changed = true }
        }
        let directionItem = null
        if (changed) {
          bump(a)
          const d = state.choiceItems[0]
          if (d.approved) { d.approved = false; d.approvedAt = null; bump(d); directionItem = d }
        }
        derive()
        return ok({ storyAnswer: a, directionItem })
      }
      if (method === 'POST' && story[2] === '/summary') {
        if (body.expectedVersion !== a.version) return conflict(a, 'STORY_ANSWER')
        derive()
        if (!a.valid) return fail(422, 'VALIDATION_FAILED', '정리할 수 있는 답이 아니에요.')
        const text = summaryOf(a)
        if (a.summaryText !== text) { a.summaryText = text; a.summarizedAt = '2026-11-25T00:00:00.000000Z'; bump(a) }
        derive()
        return ok(a)
      }
      if (method === 'POST' && story[2] === '/followup') {
        if (!FOLLOWUP[a.questionKey]) return fail(422, 'VALIDATION_FAILED', '이 질문에는 도움 질문이 없어요.')
        if (body.expectedVersion !== a.version) return conflict(a, 'STORY_ANSWER')
        if (a.followupText !== FOLLOWUP[a.questionKey]) { a.followupText = FOLLOWUP[a.questionKey]; bump(a) }
        return ok(a)
      }
    }
    if (method === 'PUT' && pathname === '/api/onboarding/progress') {
      const pr = state.progress
      if (body.lastQuestionPath !== undefined) pr.lastQuestionPath = body.lastQuestionPath
      if (body.positions) Object.assign(pr.positions, body.positions)
      if (body.brandIntroSeen) pr.brandIntroSeen = true
      pr.positionUpdatedAt = '2026-11-25T00:00:00.000000Z'
      return ok(pr)
    }
    return fail(404, 'RESOURCE_NOT_FOUND', '없는 경로예요.')
  }

  async function route(route) {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const method = request.method()
    const body = request.postData() ? JSON.parse(request.postData()) : undefined
    const entry = { method, pathname, body }
    log.push(entry)
    const name = method + ' ' + pathname
    const apply = () => handle(method, pathname, body)
    const hook = hooks[name]
    if (hook) {
      const handled = await hook({ route, body, apply, entry })
      if (handled) return
    }
    const result = apply()
    entry.status = result.status
    await route.fulfill({ status: result.status, json: result.json })
  }

  return { state, log, hooks, route, derive, calls: (name) => log.filter((e) => e.method + ' ' + e.pathname === name) }
}

module.exports = { createFake, FOLLOWUP }
