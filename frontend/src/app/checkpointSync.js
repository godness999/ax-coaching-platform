import { isConflict, outcomeUnknown } from '../services/api/client'
import { acceptCheckpoint, buildCheckpoint } from '../services/api/checkpoints'
import { stageKeys } from '../services/api/onboarding'
import { stageBlockedNotice } from './questionContent'

// 단계 정리 하나(D-CP-01 만들기, D-CP-02 확인)의 서버 연동.
// - 정리 문단·입력 해시·상태는 서버 응답(쓰기 응답, D-ON-01)만 쓴다. 화면에서 정리나 확인 상태를 만들거나 판정하지 않는다.
// - 정리를 만들기 전에 이 단계의 입력을 먼저 저장하고 D-ON-01로 현재 상태를 읽는다. 이미 현재 입력의 정리(READY·ACCEPTED)이면 만들지 않는다.
// - 확인은 사용자가 화면에서 본 정리의 inputHash·version을 보낸다. 서버의 새 해시로 바꿔 보내지 않고 409에도 다시 보내지 않는다.
//   입력이 바뀌었다는 409(CHECKPOINT_INPUT_CHANGED)는 정리를 다시 만들어 보여줄 뿐 새 정리를 대신 확인하지 않는다.
// - 응답을 모르는 확인은 다시 보내지 않고 D-ON-01로 반영 여부를 확인한다. 확인이 저장된 뒤 재조회가 실패하면 synced=false로 알려 이동하지 않는다.
// - 이 단계의 요청은 한 줄(큐)로 직렬화한다.
const newer = (a, b) => BigInt(a.version) > BigInt(b.version)
const rebuildStates = ['NOT_BUILT', 'STALE', 'NEEDS_RECHECK']

export function createCheckpointSync({ store, stageKey }) {
  const index = stageKeys.indexOf(stageKey)
  const listeners = new Set()
  let chain = Promise.resolve()
  let inFlight = null
  // 쓰기 응답으로 받은 정리. 그 뒤 D-ON-01 재조회가 성공할 때까지만 둔다(재조회 결과가 더 낮은 version이면 이 값을 쓴다).
  let local = null
  let state = { phase: 'idle', message: '', failure: null, unsynced: false, accepted: null }

  function set(patch) {
    state = { ...state, ...patch }
    listeners.forEach((notify) => notify())
  }
  function queue(task) {
    const run = chain.then(task)
    chain = run.then(() => {}, () => {})
    return run
  }
  const data = () => store.getSnapshot().data
  const fromServer = () => data()?.checkpoints[index] ?? null

  function current() {
    const server = fromServer()
    return local && (!server || !newer(server, local)) ? local : server
  }

  // 지금 단계에 속한 입력을 저장한다(작가 소개: 프로필, 처음 이야기: 답·첫 방향, 브랜드·디자인: 그 항목들의 고른 후보 문장).
  async function flushInputs() {
    const drafts = store.drafts().filter((draft) => stageKey === 'ABOUT' ? draft.resource === 'creator-profile' : stageKey === 'START' && draft.resource.startsWith('story-answer:'))
    const prefix = stageKey === 'START' ? 'DIRECTION' : stageKey === 'BRAND' ? 'BRAND_' : stageKey === 'DESIGN' ? 'DESIGN_' : null
    const choices = prefix ? store.choices().filter((choice) => choice.itemKey.startsWith(prefix)) : []
    const results = await Promise.all([...drafts.map((draft) => draft.flush()), ...choices.map((choice) => choice.flushSelected())])
    return results.every(Boolean)
  }

  // 쓰기 뒤 서버 판정(D-ON-01)을 다시 읽는다. 실패하면 응답 정리를 임시로 쓴다.
  async function reread() {
    try {
      await store.refresh()
      local = null
      return true
    } catch {
      return false
    }
  }
  const rereadQuietly = () => reread().then(() => {})

  async function buildNow() {
    set({ phase: 'building', message: '', failure: null })
    let checkpoint
    try {
      checkpoint = await buildCheckpoint(stageKey)
    } catch (error) {
      return buildFailed(error)
    }
    local = checkpoint
    const synced = await reread()
    set({ phase: 'idle', unsynced: !synced })
    return { ok: true, synced }
  }

  async function buildFailed(error) {
    const code = error?.error?.code
    if (code === 'STAGE_NOT_READY') {
      await rereadQuietly()
      set({ phase: 'idle', failure: 'not-ready', message: '이 단계가 아직 준비되지 않아 정리를 만들지 않았어요. ' + stageBlockedNotice[stageKey.toLowerCase()] })
      return { ok: false, reason: 'not-ready', error }
    }
    if (!outcomeUnknown(error)) {
      await rereadQuietly()
      set({ phase: 'idle', failure: 'build', message: ['정리를 만들지 못했어요.', error.message].filter(Boolean).join(' ') })
      return { ok: false, reason: 'rejected', error }
    }
    // 응답을 모르는 경우: 정리가 만들어졌는지 재조회로 확인한다(만들기는 같은 입력이면 같은 정리를 돌려주므로 다시 눌러도 중복되지 않는다).
    if (await reread() && !rebuildStates.includes(fromServer().status)) {
      set({ phase: 'idle' })
      return { ok: true, synced: true }
    }
    set({ phase: 'idle', failure: 'build', message: '정리를 만들었는지 확인하지 못했어요. 연결을 확인한 뒤 다시 만들어 주세요. 입력은 그대로예요.' })
    return { ok: false, reason: 'unknown', error }
  }

  async function runPrepare(force) {
    set({ phase: 'preparing', message: '', failure: null })
    if (!await flushInputs()) {
      set({ phase: 'idle', failure: 'save', message: '이 단계의 입력을 저장하지 못해 정리를 만들지 않았어요. 저장 안내를 확인한 뒤 다시 시도해 주세요.' })
      return { ok: false, reason: 'save' }
    }
    let latest
    try {
      latest = await store.refresh()
      local = null
    } catch {
      set({ phase: 'idle', failure: 'refresh', message: '진행 상태를 확인하지 못해 정리를 만들지 않았어요. 연결을 확인한 뒤 다시 시도해 주세요.' })
      return { ok: false, reason: 'refresh' }
    }
    // 단계가 준비되지 않았으면 만들지 않는다(문답 가드가 그 단계로 돌려보낸다). 서버 가드를 우회하지 않는다.
    if (!latest.stageStatus[stageKey.toLowerCase()].ready) {
      set({ phase: 'idle', failure: 'not-ready', message: '이 단계가 아직 준비되지 않았어요. ' + stageBlockedNotice[stageKey.toLowerCase()] })
      return { ok: false, reason: 'not-ready' }
    }
    if (force || rebuildStates.includes(latest.checkpoints[index].status)) return buildNow()
    set({ phase: 'idle' })
    return { ok: true, synced: true, built: false }
  }

  async function acceptFailed(error, shown) {
    const code = error?.error?.code
    if (code === 'CHECKPOINT_INPUT_CHANGED') {
      // 보고 있던 정리가 오래됐다. 최신 입력으로 정리를 다시 만들어 보여주고, 사용자가 다시 확인하게 한다.
      const built = await buildNow()
      const lead = '확인하려던 정리는 그 사이 바뀐 입력으로 오래된 정리가 되어 확인하지 않았어요.'
      set({ message: built.ok ? lead + ' 최신 정리를 새로 만들었으니 내용을 읽어보고 다시 확인해 주세요.' : [lead, state.message].filter(Boolean).join(' ') })
      return { ok: false, reason: 'input-changed', error }
    }
    if (code === 'CHECKPOINT_NOT_BUILT') {
      await rereadQuietly()
      set({ failure: 'build', message: '정리가 아직 만들어지지 않아 확인하지 않았어요. 정리를 만든 뒤 내용을 읽고 확인해 주세요.' })
      return { ok: false, reason: 'not-built', error }
    }
    if (code === 'STAGE_NOT_READY') {
      await rereadQuietly()
      set({ failure: 'not-ready', message: '이 단계가 아직 준비되지 않아 확인하지 않았어요. ' + stageBlockedNotice[stageKey.toLowerCase()] })
      return { ok: false, reason: 'not-ready', error }
    }
    if (isConflict(error)) {
      const synced = await reread()
      set({ message: '다른 곳에서 이 정리가 먼저 바뀌어 확인하지 않았어요.' + (synced ? ' 최신 정리를 불러왔으니 내용을 읽어보고 다시 확인해 주세요.' : ' 최신 상태도 불러오지 못했어요. 연결을 확인해 주세요.') })
      return { ok: false, reason: 'conflict', error }
    }
    if (!outcomeUnknown(error)) {
      set({ message: ['정리를 확인하지 못했어요.', error.message, ...(error.error?.fieldErrors ?? []).map((field) => field.message)].filter(Boolean).join(' ') })
      return { ok: false, reason: 'rejected', error }
    }
    // 응답을 모르는 확인: 다시 보내지 않고 재조회로 확인한다. 같은 정리가 확인돼 있으면 성공으로 본다(결과 버전은 이 응답으로 알 수 없음).
    if (!await reread()) {
      set({ message: '확인이 저장됐는지 확인하지 못했어요. 연결을 확인한 뒤 다시 확인해 주세요. 정리는 그대로예요.' })
      return { ok: false, reason: 'unknown', error }
    }
    const latest = fromServer()
    if (latest.status === 'ACCEPTED' && latest.inputHash === shown.inputHash) return { ok: true, synced: true, result: null, recovered: true }
    set({ message: '확인하지 못했어요. 정리는 그대로예요. 내용을 확인하고 다시 눌러주세요.' })
    return { ok: false, reason: 'failed', error }
  }

  async function runAccept(shown) {
    set({ phase: 'accepting', message: '', failure: null, accepted: null })
    let data
    try {
      data = await acceptCheckpoint(stageKey, shown.version, shown.inputHash)
    } catch (error) {
      const result = await acceptFailed(error, shown)
      set({ phase: 'idle' })
      return result
    }
    local = data.checkpoint
    // 응답의 결과 버전은 서버가 기록·연결한 것이다. 완료·단계 판정은 D-ON-01로 다시 읽어 확인한다.
    if (!await reread()) {
      set({ phase: 'idle', unsynced: true, accepted: data.result })
      return { ok: true, synced: false, result: data.result }
    }
    const latest = fromServer()
    if (latest.status !== 'ACCEPTED') {
      set({ phase: 'idle', accepted: null, message: '확인은 저장됐지만 그 사이 입력이 바뀌어 이 정리를 다시 확인해야 해요. 최신 정리를 읽어보고 다시 확인해 주세요.' })
      return { ok: false, reason: 'changed-after', result: data.result }
    }
    set({ phase: 'idle', unsynced: false, accepted: data.result })
    return { ok: true, synced: true, result: data.result }
  }

  const sync = {
    stageKey,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    current,
    // 화면 진입: 입력 저장 → D-ON-01 → 필요할 때만 D-CP-01. 진행 중이면 같은 작업을 돌려준다(중복 요청 방지).
    prepare({ force = false } = {}) {
      if (inFlight) return inFlight
      inFlight = queue(() => runPrepare(force)).finally(() => { inFlight = null })
      return inFlight
    },
    // D-CP-02. 사용자가 본 정리(status READY)의 version·inputHash로만 보낸다.
    accept() {
      if (inFlight) return Promise.resolve({ ok: false, reason: 'busy' })
      const shown = current()
      if (!shown || shown.status !== 'READY' || !shown.inputHash) return Promise.resolve({ ok: false, reason: 'not-ready-to-accept' })
      inFlight = queue(() => runAccept({ version: shown.version, inputHash: shown.inputHash })).finally(() => { inFlight = null })
      return inFlight
    },
    // 확인·정리는 저장됐지만 재조회하지 못했을 때, 요청을 다시 보내지 않고 상태만 다시 읽는다.
    async recheck() {
      const ok = await reread()
      if (ok) set({ unsynced: false, message: '' })
      return ok
    },
    dismissMessage() { if (state.message) set({ message: '' }) },
  }
  return sync
}
