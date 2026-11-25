import { parseQuestionLocation } from './questionRoutes'

// D-ON-02 문답 위치 저장. 서버는 버전 없이 마지막 쓰기가 이기므로 이 탭에서는 요청을 한 줄로 보내고,
// 보내는 동안 생긴 새 위치는 모아 두었다가 앞 요청이 끝난 뒤 보낸다(늦은 요청이 최신 위치를 덮지 않음).
// API 6.1 형식에 맞는 문답 주소만 보낸다. 관리 주소·mode·managementPath는 다루지 않는다.
const pathPattern = /^\/questions(\/[A-Za-z0-9_-]{1,80}){0,5}(\?[A-Za-z0-9_=&-]{0,200})?$/
const positionKeys = { about: 'ABOUT', start: 'START', brand: 'BRAND', design: 'DESIGN' }

function merge(base, update) {
  if (!update) return base
  if (!base) return update
  const positions = { ...base.positions, ...update.positions }
  const result = { ...base, ...update }
  if (Object.keys(positions).length) result.positions = positions
  else delete result.positions
  return result
}

export function progressUpdateFor(pathname, search, current) {
  const location = parseQuestionLocation(pathname)
  if (!location || location.kind === 'welcome') return null
  const path = pathname + search
  if (path.length > 300 || !pathPattern.test(path)) return null
  const update = {}
  if (current.lastQuestionPath !== path) update.lastQuestionPath = path
  const key = location.kind === 'stage' && positionKeys[location.stageId]
  // 브랜드 안내(intro)는 다시 보기용이라 단계의 재개 위치로 남기지 않는다(이전 로컬 동작과 같음).
  if (key && search.startsWith('?') && search.length <= 100 && !search.includes('intro=') && current.positions[key] !== search) {
    update.positions = { [key]: search }
  }
  return Object.keys(update).length ? update : null
}

export function createProgressSync({ progress, put, onSaved }) {
  const listeners = new Set()
  let known = progress          // 마지막으로 확인한 서버 저장본
  let pending = null            // 아직 보내지 않은 변경
  let inflight = null           // 보내는 중인 변경
  let running = null
  let state = { phase: 'idle', message: '' }

  const set = (patch) => { state = { ...state, ...patch }; listeners.forEach((notify) => notify()) }
  const desired = () => merge(merge(known, inflight), pending)

  async function pump() {
    while (pending) {
      inflight = pending
      pending = null
      set({ phase: 'saving', message: '' })
      try {
        const saved = await put(inflight)
        known = saved
        inflight = null
        // 뒤에 보낼 위치가 있으면 그 응답이 최종값이므로 중간 응답은 화면 자료에 반영하지 않는다.
        if (!pending) onSaved(saved)
      } catch (error) {
        pending = merge(inflight, pending)
        inflight = null
        const status = error?.kind === 'http' ? ` (HTTP ${error.status})` : ''
        set({ phase: 'failed', message: `이어하기 위치를 저장하지 못했어요${status}. 다음 이동 때 다시 저장하거나 지금 다시 시도할 수 있어요.` })
        return false
      }
    }
    set({ phase: 'idle', message: '' })
    return true
  }

  function send() {
    if (running) return running.then(() => (pending ? send() : state.phase !== 'failed'))
    if (!pending) return Promise.resolve(state.phase !== 'failed')
    running = pump().finally(() => { running = null })
    return running
  }

  return {
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    remember(pathname, search) {
      const update = progressUpdateFor(pathname, search, desired())
      if (!update) return
      pending = merge(pending, update)
      send()
    },
    // 브랜드 안내 확인. 저장이 끝나야 다음 화면으로 이동한다.
    markBrandIntroSeen() {
      if (known.brandIntroSeen) return Promise.resolve(true)
      pending = merge(pending, { brandIntroSeen: true })
      return send()
    },
    retry: () => send(),
    // 재조회로 받은 서버 위치. 보내는 중이거나 보낼 위치가 없을 때만 기준으로 삼는다.
    serverChanged(next) {
      if (!inflight && !pending) known = next
    },
  }
}
