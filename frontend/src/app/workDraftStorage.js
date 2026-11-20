import { isStoredWorkDraft } from './workDraftModel'

// 제작 작업 초안을 이 브라우저 IndexedDB에 시연용으로만 저장한다. 서버 저장이나 인증을 대체하지 않는다.
// 읽기 → revision 비교 → 쓰기를 readwrite 트랜잭션 하나에서 처리한다. 같은 저장소의 readwrite 트랜잭션은
// 탭(연결)이 달라도 브라우저가 만든 순서대로 하나씩 실행하므로, 탭 사이 저장이 서로 끼어들거나 덮어쓰지 않는다.
// 문답 기록(localStorage v2)과 사진 원본 DB(ax-coaching-platform-depth)와는 분리한다.
export const workDbName = 'ax-coaching-platform-depth-work'
const workDbVersion = 1
const recordStore = 'records'
export const workRecordKey = 'drafts'
export const workStorageVersion = 1
// 이전 단계(이 브랜치의 미병합 구현)가 쓰던 localStorage 키. IndexedDB 기록이 없을 때 한 번 옮기고 원문은 지우지 않는다.
export const legacyWorkStorageKey = 'ax-coaching-platform:depth:work-drafts'
// 다른 탭에 '저장소가 바뀌었다'는 신호만 보낸다(데이터는 각 탭이 IndexedDB에서 다시 읽는다).
export const workChannelName = 'ax-coaching-platform:depth:work-drafts'

const isRecord = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/** current: v1 기록 · newer: 더 새로운 형식 · unreadable: 손상·구조 오류. newer·unreadable은 쓰기를 막는다. */
export function classifyWorkState(value) {
  if (isRecord(value) && value.version === workStorageVersion && Array.isArray(value.works) && value.works.every(isStoredWorkDraft)
    && new Set(value.works.map(({ id }) => id)).size === value.works.length) return 'current'
  if (isRecord(value) && typeof value.version === 'number' && value.version > workStorageVersion) return 'newer'
  return 'unreadable'
}

export function readLegacyWorkDrafts() {
  let raw
  try {
    raw = window.localStorage.getItem(legacyWorkStorageKey)
  } catch {
    return { kind: 'unavailable' }
  }
  if (raw === null) return { kind: 'empty' }
  try {
    const value = JSON.parse(raw)
    const kind = classifyWorkState(value)
    return kind === 'current' ? { kind, value } : { kind, raw }
  } catch {
    return { kind: 'unreadable', raw }
  }
}

export function preserveLegacyWorkDrafts(raw, stamp) {
  window.localStorage.setItem(legacyWorkStorageKey + ':unreadable-' + stamp, raw)
}

let connection = null
function openWorkDb() {
  if (!connection) {
    connection = new Promise((resolve, reject) => {
      let request
      try {
        request = window.indexedDB.open(workDbName, workDbVersion)
      } catch (error) {
        reject(error)
        return
      }
      request.onupgradeneeded = () => {
        if (!request.result.objectStoreNames.contains(recordStore)) request.result.createObjectStore(recordStore)
      }
      request.onsuccess = () => {
        const db = request.result
        db.onversionchange = () => { db.close(); connection = null }
        db.onclose = () => { connection = null }
        resolve(db)
      }
      request.onerror = () => reject(request.error)
    })
    connection.catch(() => { connection = null })
  }
  return connection
}

const failureKind = (error) => (error?.name === 'QuotaExceededError' ? 'quota' : 'failed')

/**
 * recipe(state, write)를 readwrite 트랜잭션 하나에서 실행한다.
 * - state: { kind: 'missing' | 'current' | 'newer' | 'unreadable', value? }
 * - write(value, key = 'drafts'): 같은 트랜잭션 안에서 기록한다.
 * recipe가 돌려준 값은 커밋이 끝난 뒤에만 돌려준다. 중간에 실패하면 아무것도 기록되지 않는다(트랜잭션 취소).
 * 실패: { error: 'quota' | 'failed' } 또는 열기 실패 { error: 'unavailable' | 'newer', source: 'open' }
 */
export async function transactWorkDrafts(recipe) {
  let db
  try {
    db = await openWorkDb()
  } catch (error) {
    return { error: error?.name === 'VersionError' ? 'newer' : 'unavailable', source: 'open' }
  }
  return new Promise((resolve) => {
    let outcome = null
    let failure = null
    let tx
    try {
      tx = db.transaction(recordStore, 'readwrite')
    } catch {
      connection = null
      resolve({ error: 'unavailable', source: 'open' })
      return
    }
    const store = tx.objectStore(recordStore)
    const request = store.get(workRecordKey)
    request.onsuccess = () => {
      try {
        const raw = request.result
        const state = raw === undefined ? { kind: 'missing' } : { kind: classifyWorkState(raw), value: raw }
        outcome = recipe(state, (value, key = workRecordKey) => store.put(value, key))
      } catch (error) {
        failure = error
        try { tx.abort() } catch { /* 이미 끝난 트랜잭션 */ }
      }
    }
    tx.oncomplete = () => resolve(outcome)
    tx.onabort = () => resolve({ error: failureKind(failure || tx.error) })
  })
}
