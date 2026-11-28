import { useEffect, useEffectEvent, useRef, useState } from 'react'
import { useSession } from './authState.js'
import { revisionPageSizeDefault } from '../services/api/productDescriptions'

// 상품 소개글 전체 버전 기록(EP-WR-06)의 조회 상태. 서버 목록만 쓰며 브라우저 저장소의 자료로 대신하지 않는다.
// - 한 번에 한 페이지(기본 20개)만 읽는다(전체를 무제한으로 읽지 않음). confirmedOnly=true는 ‘확정 이력’(한 번이라도 확정된 모든 버전)이다.
// - 조회 실패는 빈 목록으로 보지 않는다(phase: failed + 다시 불러오기).
// - 문서가 바뀌거나 더 새 요청을 보냈으면 늦게 온 앞 응답은 버린다(호출부는 문서 ID를 key로 이 훅을 쓰는 컴포넌트를 새로 만든다).
// - tick: 편집 상태가 기준 저장본을 바꾸거나 AI 작업 결과를 받을 때마다 오르는 값. 기록을 펼쳐 둔 동안 오르면 같은 조건으로 다시 읽는다
//   (AI 초안이 이력에만 더해지면 문서 version은 그대로이므로 version만으로 판단하지 않는다).
export function useRevisionHistory(documentId, tick) {
  const { listDocumentRevisions } = useSession().api
  const [state, setState] = useState({ open: false, confirmedOnly: false, page: 0, phase: 'idle', data: null, error: '' })
  const stateRef = useRef(state)
  const seq = useRef(0)
  const mounted = useRef(false)
  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

  function apply(patch) {
    stateRef.current = { ...stateRef.current, ...patch }
    setState(stateRef.current)
  }

  async function load({ confirmedOnly = stateRef.current.confirmedOnly, page = stateRef.current.page } = {}) {
    if (!documentId) return
    const token = ++seq.current
    // 앞 조건의 목록은 조건이 같을 때만 남긴다(다른 조건의 항목을 섞어 보이지 않음).
    const keep = stateRef.current.data && stateRef.current.data.confirmedOnly === confirmedOnly && stateRef.current.data.page === page
    apply({ open: true, confirmedOnly, page, phase: 'loading', error: '', data: keep ? stateRef.current.data : null })
    try {
      const data = await listDocumentRevisions(documentId, { page, size: revisionPageSizeDefault, confirmedOnly })
      if (!mounted.current || token !== seq.current) return
      apply({ phase: 'ready', data })
    } catch (err) {
      if (!mounted.current || token !== seq.current) return
      apply({ phase: 'failed', data: null, error: err?.kind === 'http' && err.status === 404 ? '이 상품 소개글 문서를 서버에서 찾을 수 없어 버전 기록을 불러오지 못했어요.'
        : (err?.message || '버전 기록을 불러오지 못했어요.') })
    }
  }

  const onTick = useEffectEvent(() => { if (stateRef.current.open) load() })
  useEffect(() => { onTick() }, [tick])

  function hide() {
    seq.current++
    apply({ open: false, phase: 'idle', data: null, error: '' })
  }

  return {
    ...state,
    // 펼칠 때마다 첫 페이지부터 다시 읽는다(버전 기록 화면 다시 열기 = 최신 목록).
    toggle: () => (stateRef.current.open ? hide() : load({ page: 0 })),
    filter: (confirmedOnly) => load({ confirmedOnly, page: 0 }),
    goPage: (page) => load({ page }),
    retry: () => load(),
  }
}
