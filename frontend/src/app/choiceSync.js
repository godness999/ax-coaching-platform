import { isConflict, outcomeUnknown } from '../services/api/client'
import { approveChoice, editCandidate, requestGeneration, selectCandidate } from '../services/api/choices'
import { itemKeys } from '../services/api/onboarding'
import { staleJobMessage } from './mockJobContext'
import { textError } from './onboardingWrites'
import { createServerDraft, draftStoragePrefix } from './serverDraft'

// 후보 항목 하나(첫 방향·브랜드 영역·디자인 항목)의 서버 연동(D-CH-02~04, D-AI-01·02).
// - 항목 version 하나를 선택·편집·생성 접수가 함께 쓰므로 이 항목의 쓰기는 모두 한 큐로 보낸다(오래된 version 병렬 사용 없음).
// - 편집문은 후보마다 따로 저장 대기 입력을 둔다(serverDraft 재사용: 디바운스·409 비교·탭별 임시 보관). 서버는 선택한 후보만 편집하게 하므로
//   선택을 바꾸기 전과 새 후보를 요청하기 전에 지금 고른 후보의 입력을 먼저 저장하고, 저장하지 못하면 진행하지 않는다.
// - 후보 묶음(generationNo)이 바뀌면 이전 묶음의 입력은 더 보내지 않고 새 묶음에 옮기지도 않는다(임시 보관은 남아 '이전 후보의 입력'으로 보임).
// - 생성은 사용자 행동마다 Idempotency-Key를 만들고, 결과를 모르는 실패의 재전송은 같은 키·같은 expectedVersion을 보낸다.
// - 확정(D-CH-05)은 지금 고른 후보의 입력을 먼저 저장한 뒤 같은 큐에서 그 시점의 항목 version으로 보낸다. 확정·결과 버전은 서버 응답으로만 알고
//   (결과 버전을 화면에서 만들지 않음), 충돌(409)에는 최신 version으로 다시 보내지 않으며, 응답을 모르는 실패는 다시 보내지 않고 재조회로 확인한다.
// - 후보·선택·확정 상태는 서버 응답(D-ON-01, 쓰기 응답)으로만 바꾼다. 작업 결과를 화면에서 만들거나 적용하지 않는다.
const editMax = 5000
const validId = (value) => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)

function newKey() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

export const jobFailureMessages = {
  SOURCE_CHANGED: staleJobMessage,
  INVALID_AI_OUTPUT: '준비한 결과의 형식이 맞지 않아 적용하지 않았어요. 지금 후보와 고친 문장·선택은 그대로 있어요.',
  PROVIDER_TIMEOUT: '생성 서비스가 제때 응답하지 않아 준비하지 못했어요. 지금 후보는 그대로 있어요.',
  PROVIDER_RATE_LIMITED: '생성 서비스의 요청 한도에 걸려 준비하지 못했어요. 잠시 뒤 다시 준비해 주세요.',
  PROVIDER_UNAVAILABLE: '생성 서비스를 쓸 수 없어 준비하지 못했어요. 지금 후보는 그대로 있어요.',
  WORKER_INTERRUPTED: '서버 작업이 중간에 멈춰 결과를 적용하지 않았어요. 지금 후보는 그대로 있어요.',
  QUEUE_EXPIRED: '대기 시간이 지나 준비를 시작하지 못했어요. 지금 후보는 그대로 있어요.',
  RESULT_SAVE_FAILED: '준비한 결과를 저장하지 못했어요. 지금 후보는 그대로 있어요.',
}

function acceptanceProblem(error) {
  const code = error?.error?.code
  if (code === 'AI_NOT_CONFIGURED') return '서버에 후보 생성 기능이 설정되지 않아 접수하지 않았어요. 설정을 확인한 뒤 다시 요청해 주세요.'
  if (code === 'AI_QUEUE_FULL') return '준비 중인 작업이 많아 지금은 접수하지 않았어요. 잠시 뒤 다시 요청해 주세요.'
  if (error?.kind === 'http') return `서버가 요청을 처리하지 못했어요 (HTTP ${error.status}). 같은 요청을 다시 보내도 중복으로 만들어지지 않아요.`
  return '요청이 접수됐는지 확인하지 못했어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.'
}

export function createChoiceSync({ store, itemKey, tracker }) {
  const index = itemKeys.indexOf(itemKey)
  const listeners = new Set()
  let chain = Promise.resolve()
  let bundle = null
  let pendingGenerate = null
  let watchers = 0
  let approval = null
  let state = { acceptance: null, jobId: null, job: null, dismissed: true, handled: null, applied: null, notice: '', message: '', selecting: 0, approving: false, autoStarted: false }

  const item = () => store.getSnapshot().data?.choiceItems[index] ?? null
  function set(patch) {
    state = { ...state, ...patch }
    listeners.forEach((notify) => notify())
  }
  function queue(task) {
    const run = chain.then(task)
    chain = run.then(() => {}, () => {})
    return run
  }
  const refreshItem = async () => (await store.refresh()).choiceItems[index]

  // 서버 후보 묶음이 바뀌면 이전 묶음의 입력을 멈춘다(보관 기록은 남김).
  function syncBundle(dto) {
    const generation = dto.generationNo ?? 0
    if (bundle?.generation === generation) return bundle
    for (const draft of bundle?.drafts.values() ?? []) draft.retire()
    bundle = { generation, drafts: new Map() }
    return bundle
  }

  function draftFor(candidateId) {
    const dto = item()
    if (!dto || !candidateId) return null
    const current = syncBundle(dto)
    if (current.drafts.has(candidateId)) return current.drafts.get(candidateId)
    const candidate = dto.candidates.find((c) => c.choiceCandidateId === candidateId)
    if (!candidate) return null
    const valueOf = (row) => row.candidates.find((c) => c.choiceCandidateId === candidateId)?.editedText ?? null
    const draft = createServerDraft({
      resource: `choice-edit:${itemKey}:${current.generation}:${candidateId}`,
      fields: { editedText: { label: '방향 ' + (candidate.candidateNo + 1) + ' 문장', max: editMax } },
      dto,
      read: (row) => ({ version: row.version, values: { editedText: valueOf(row) } }),
      // 편집문은 정규화하지 않는다: ""는 '모두 지운 편집'이며 원문으로 되돌리지 않는다(API 3.7).
      normalize: (_, raw) => (typeof raw === 'string' ? raw : null),
      validate: (field, value) => (value === null ? '고친 문장을 다시 입력해 주세요.' : textError(field, value, editMax)),
      send: (expectedVersion, { editedText }) => editCandidate(itemKey, candidateId, expectedVersion, editedText),
      fetchLatest: refreshItem,
      onServer: (row) => { store.applyChoiceItem(row); serverChanged(row) },
      queue,
      rebaseUnchanged: true,
    })
    current.drafts.set(candidateId, draft)
    return draft
  }

  // 지금 서버에서 고른 후보의 저장 대기 입력을 먼저 저장한다(선택 변경·생성 요청·화면 이동 전).
  function flushSelected() {
    const dto = item()
    const draft = dto?.selectedCandidateId ? draftFor(dto.selectedCandidateId) : null
    return draft ? draft.flush() : Promise.resolve(true)
  }

  function trackJob(jobId, initial) {
    tracker.track(jobId, initial)
    set({ jobId, job: tracker.get(jobId), dismissed: false, handled: null, applied: null })
  }

  // 서버가 알려준 진행 중 작업(새로고침·다른 탭·AI_JOB_IN_PROGRESS)을 이어서 보여준다.
  function syncJob(dto) {
    if (dto.pendingAiJobId && dto.pendingAiJobId !== state.jobId) trackJob(dto.pendingAiJobId)
  }

  // 재조회·쓰기 응답으로 받은 서버 항목. 묶음이 같으면 후보 입력들의 기준 version을 맞춘다.
  function serverChanged(dto) {
    if (!dto) return
    const current = syncBundle(dto)
    for (const draft of current.drafts.values()) draft.serverChanged(dto)
    syncJob(dto)
  }

  tracker.subscribe((jobId) => {
    if (jobId !== state.jobId) return
    const entry = tracker.get(jobId)
    const patch = { job: entry }
    if (entry.phase !== 'polling' && entry.refresh === 'done' && state.handled !== jobId) {
      patch.handled = jobId
      const job = entry.job
      if (job?.status === 'SUCCEEDED') {
        const latest = item()
        const ids = job.result.resourceIds
        patch.dismissed = true
        // 작업을 보여주는 화면이 열려 있고, D-ON-01로 다시 읽은 현재 묶음이 이 작업의 결과일 때만 '새 후보 도착'으로 본다
        // (화면을 떠나 있던 동안 끝났거나 더 새 묶음이 있으면 화면을 옮기지 않는다).
        if (watchers > 0 && latest && latest.choiceItemId === ids.choiceItemId && latest.generationNo === ids.generationNo) patch.applied = jobId
      } else if (job?.status === 'CANCELLED') {
        patch.dismissed = true
        patch.notice = '준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.'
      }
    }
    set(patch)
  })

  async function sendSelection(candidateId) {
    const before = item()
    if (!before.candidates.some((c) => c.choiceCandidateId === candidateId)) return { ok: false, reason: 'missing' }
    if (before.selectedCandidateId === candidateId) return { ok: true }
    try {
      const dto = await selectCandidate(itemKey, before.version, candidateId)
      store.applyChoiceItem(dto)
      serverChanged(dto)
      return { ok: true }
    } catch (error) {
      if (isConflict(error)) {
        try { await refreshItem() } catch { return { ok: false, reason: 'conflict', error, latestUnavailable: true } }
        return { ok: false, reason: 'conflict', error }
      }
      if (!outcomeUnknown(error)) return { ok: false, reason: 'rejected', error }
      // 응답을 받지 못했거나 5xx: 다시 보내지 않고 재조회로 반영 여부를 확인한다(API 3.6).
      try {
        const latest = await refreshItem()
        return latest.selectedCandidateId === candidateId ? { ok: true } : { ok: false, reason: 'failed', error }
      } catch {
        return { ok: false, reason: 'unknown', error }
      }
    }
  }

  const sameConfirmation = (latest, before) => latest.approved && latest.selectedCandidateId === before.selectedCandidateId &&
    latest.generationNo === before.generationNo && latest.text === before.text && BigInt(latest.version) >= BigInt(before.version)

  async function approvalFailed(error, before) {
    if (isConflict(error)) {
      try { await refreshItem() } catch { return { ok: false, reason: 'conflict', error, latestUnavailable: true } }
      return { ok: false, reason: 'conflict', error }
    }
    if (!outcomeUnknown(error)) return { ok: false, reason: 'rejected', error }
    // 응답을 받지 못했거나 5xx: 확정을 다시 보내지 않고 재조회로 반영 여부를 확인한다(API 6.4 '응답 유실 후 재전송').
    let latest
    try { latest = await refreshItem() } catch { return { ok: false, reason: 'unknown', error } }
    // 결과 버전은 이 응답으로 알 수 없다(새로 기록됐는지는 D-RS-01 범위). 확정 자체만 서버 상태로 확인한다.
    if (sameConfirmation(latest, before)) return { ok: true, synced: true, results: null, recovered: true }
    return { ok: false, reason: BigInt(latest.version) === BigInt(before.version) ? 'failed' : 'conflict', error }
  }

  async function sendApproval(candidateId, generationNo) {
    const before = item()
    // 저장하는 사이 다른 곳에서 후보 묶음·선택이 바뀌었으면 보고 있던 후보가 아니므로 확정하지 않는다.
    if (!before || before.selectedCandidateId !== candidateId || before.generationNo !== generationNo || before.pendingAiJobId) return { ok: false, reason: 'changed' }
    let data
    try {
      data = await approveChoice(itemKey, before.version)
    } catch (error) {
      return approvalFailed(error, before)
    }
    store.applyChoiceItem(data.choiceItem)
    serverChanged(data.choiceItem)
    // 확정 응답에는 완료·단계 판정이 없으므로 D-ON-01을 다시 읽는다. 다시 읽지 못해도 확정은 저장된 것이므로 확정을 반복하지 않는다.
    try { await store.refresh() } catch { return { ok: true, synced: false, results: data.results } }
    return { ok: true, synced: true, results: data.results }
  }

  async function doApprove() {
    const dto = item()
    const selected = dto?.selectedCandidateId
    if (!dto || !selected || !dto.candidates.some((c) => c.choiceCandidateId === selected)) return { ok: false, reason: 'missing' }
    if (dto.pendingAiJobId || activeJob() || (state.acceptance && ['queued', 'sending'].includes(state.acceptance.phase))) return { ok: false, reason: 'job' }
    if (!await flushSelected()) return { ok: false, reason: 'save' }
    return queue(() => sendApproval(selected, dto.generationNo))
  }

  async function sendGeneration(key, fixedVersion) {
    const expectedVersion = fixedVersion ?? item().version
    set({ acceptance: { key, expectedVersion, phase: 'sending' } })
    let accepted
    try {
      accepted = await requestGeneration(itemKey, expectedVersion, key)
    } catch (error) {
      return generationFailed(error, key, expectedVersion)
    }
    // 202는 접수일 뿐이다. 작업 상태는 D-AI-01로 따로 확인한다.
    set({ acceptance: null })
    trackJob(accepted.aiJobId, accepted)
    // 접수로 바뀐 항목 version·pendingAiJobId를 맞춘다(AiJobAccepted에는 항목 version이 없음, API 4.2).
    // 실패해도 작업은 계속 추적하고, 다음 쓰기의 409·작업 종료 뒤 재조회로 맞춘다.
    try { await refreshItem() } catch { /* 진행 상태는 작업 조회로 계속 보인다 */ }
    return { ok: true, jobId: accepted.aiJobId }
  }

  async function generationFailed(error, key, expectedVersion) {
    const code = error?.error?.code
    if (error?.kind === 'http' && error.status === 429) {
      const wait = error.retryAfter ?? 60
      set({ acceptance: { key, expectedVersion, phase: 'limited', retryAt: Date.now() + wait * 1000,
        message: `새 후보 요청이 잠시 많아 접수하지 않았어요. ${wait}초 뒤에 다시 요청할 수 있어요.` } })
      return { ok: false }
    }
    if (code === 'AI_JOB_IN_PROGRESS' && validId(error.error.details?.aiJobId)) {
      // 이미 진행 중인 작업이 있다: 새로 만들지 않고 서버가 알려준 그 작업을 이어서 보여준다.
      set({ acceptance: null, notice: '이미 준비 중인 작업이 있어 그 작업을 이어서 보여드려요.' })
      trackJob(error.error.details.aiJobId)
      try { await refreshItem() } catch { /* 작업 조회로 계속 확인 */ }
      return { ok: false, reason: 'in-progress' }
    }
    if (isConflict(error)) {
      set({ acceptance: null, message: '다른 곳에서 이 항목이 먼저 바뀌어 새 후보를 요청하지 않았어요. 최신 상태를 불러왔으니 다시 준비해 주세요.' })
      try { await refreshItem() } catch { set({ message: '다른 곳에서 이 항목이 먼저 바뀌어 새 후보를 요청하지 않았어요. 최신 상태도 불러오지 못했어요. 연결을 확인해 주세요.' }) }
      return { ok: false, reason: 'conflict' }
    }
    if (outcomeUnknown(error)) {
      set({ acceptance: { key, expectedVersion, phase: 'unknown', message: acceptanceProblem(error) } })
      return { ok: false, reason: 'unknown' }
    }
    const details = (error?.error?.fieldErrors ?? []).map((f) => f.message)
    set({ acceptance: null, message: ['새 후보를 요청하지 못했어요.', error.message, ...details].filter(Boolean).join(' ') })
    return { ok: false, reason: 'rejected' }
  }

  const activeJob = () => {
    const entry = state.jobId && tracker.get(state.jobId)
    return !!entry && entry.phase === 'polling' && entry.cancel.phase !== 'requested'
  }

  const sync = {
    itemKey,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    item,
    draftFor,
    // 화면에 보이는 문장: 저장 대기 입력 → 서버 편집문 → 원문 순. 빈 편집("")도 그대로 보인다.
    textOf(candidate) {
      const value = draftFor(candidate.choiceCandidateId)?.value('editedText')
      return typeof value === 'string' ? value : candidate.originalText
    },
    edit(candidateId, text) {
      const dto = item()
      if (dto?.selectedCandidateId !== candidateId) return
      draftFor(candidateId)?.edit({ editedText: text })
    },
    flushSelected,
    // D-CH-03. 고른 후보의 입력을 먼저 저장하고, 실제 서버 후보 ID로 선택한다. 성공 응답으로만 선택 상태를 바꾼다.
    select(candidateId) {
      set({ selecting: state.selecting + 1, message: '' })
      return flushSelected()
        .then((ok) => (ok ? queue(() => sendSelection(candidateId)) : { ok: false, reason: 'save' }))
        .then((result) => {
          set({ selecting: state.selecting - 1 })
          return result
        })
    },
    // D-CH-05. 성공 응답(또는 재조회로 확인한 확정)일 때만 ok. 같은 항목의 확정 요청이 진행 중이면 그 결과를 함께 받는다.
    approve() {
      if (approval) return approval
      set({ approving: true, message: '', notice: '' })
      approval = doApprove().finally(() => { approval = null; set({ approving: false }) })
      return approval
    },
    // D-CH-02. auto: 처음 들어온 항목의 자동 준비(이 탭에서 한 번). retrySame: 결과를 모르는 접수의 같은 키 재전송.
    generate({ auto = false, retrySame = false } = {}) {
      const dto = item()
      if (!dto) return Promise.resolve({ ok: false })
      const acceptance = state.acceptance
      if (acceptance && ['queued', 'sending'].includes(acceptance.phase)) return pendingGenerate
      if (dto.pendingAiJobId && dto.pendingAiJobId !== state.jobId) { trackJob(dto.pendingAiJobId); return Promise.resolve({ ok: false, reason: 'in-progress' }) }
      if (activeJob()) { set({ dismissed: false }); return Promise.resolve({ ok: false, reason: 'in-progress' }) }
      if (auto && (state.autoStarted || dto.generationNo !== null || dto.pendingAiJobId || state.jobId || acceptance)) return Promise.resolve({ ok: false })
      const same = retrySame && acceptance && ['unknown', 'limited'].includes(acceptance.phase)
      if (same && acceptance.phase === 'limited' && Date.now() < acceptance.retryAt) return Promise.resolve({ ok: false, reason: 'limited' })
      const key = same ? acceptance.key : newKey()
      const fixedVersion = same ? acceptance.expectedVersion : null
      set({ acceptance: { key, expectedVersion: fixedVersion, phase: 'queued' }, autoStarted: state.autoStarted || auto, message: '', notice: '', dismissed: false })
      pendingGenerate = flushSelected().then((ok) => {
        if (ok) return queue(() => sendGeneration(key, fixedVersion))
        set({ acceptance: null, message: '고친 문장을 먼저 저장하지 못해 새 후보를 요청하지 않았어요. 저장 안내를 확인해 주세요.' })
        return { ok: false, reason: 'save' }
      })
      return pendingGenerate
    },
    // 결과를 모르는 접수를 그만 기다린다. 이미 접수됐다면 D-ON-01의 pendingAiJobId로 그 작업이 다시 보인다.
    dropAcceptance() {
      if (!state.acceptance || ['queued', 'sending'].includes(state.acceptance.phase)) return
      set({ acceptance: null })
      refreshItem().catch(() => {})
    },
    cancel() {
      return state.jobId ? tracker.cancel(state.jobId) : Promise.resolve(false)
    },
    retryRefresh() {
      return state.jobId ? tracker.retryRefresh(state.jobId) : Promise.resolve()
    },
    // 끝난 작업(실패·찾을 수 없음)이나 취소를 요청한 작업의 안내를 닫는다. 진행 중 작업의 조회는 계속된다.
    dismiss() { set({ dismissed: true }) },
    acknowledge() { if (state.applied) set({ applied: null }) },
    // 작업 진행 대화상자를 보여주는 화면이 열려 있는 동안 등록한다.
    watch() {
      watchers++
      return () => { watchers-- }
    },
    clearNotice() { if (state.notice || state.message) set({ notice: '', message: '' }) },
    // 화면을 다시 열었을 때(새로고침 포함) 서버의 진행 중 작업을 이어서 조회한다.
    resume() {
      const dto = item()
      if (dto) syncJob(dto)
    },
    serverChanged,
    drafts: () => [...(bundle?.drafts.values() ?? [])],
    hasUnsaved() {
      return sync.drafts().some((draft) => draft.hasUnsaved()) || state.selecting > 0 || state.approving ||
        (!!state.acceptance && ['queued', 'sending'].includes(state.acceptance.phase))
    },
    // 이 탭에 남은 이전 후보 묶음의 저장하지 않은 문장(새 묶음에 자동으로 옮기지 않음).
    orphans() {
      const generation = item()?.generationNo ?? 0
      const prefix = draftStoragePrefix + 'choice-edit:' + itemKey + ':'
      const list = []
      try {
        for (let i = 0; i < sessionStorage.length; i++) {
          const key = sessionStorage.key(i)
          if (!key?.startsWith(prefix) || Number(key.slice(prefix.length).split(':')[0]) === generation) continue
          let texts = []
          let unreadable = false
          try {
            const record = JSON.parse(sessionStorage.getItem(key))
            texts = [record?.fields?.editedText, record?.previous?.fields?.editedText].filter((text) => typeof text === 'string')
          } catch {
            unreadable = true
          }
          if (texts.length || unreadable) list.push({ key, texts, unreadable })
        }
      } catch {
        return list
      }
      return list
    },
    discardOrphan(key) {
      if (!key.startsWith(draftStoragePrefix + 'choice-edit:' + itemKey + ':')) return
      try { sessionStorage.removeItem(key) } catch { /* 보관소를 쓸 수 없으면 그대로 둔다 */ }
      set({})
    },
  }
  return sync
}
