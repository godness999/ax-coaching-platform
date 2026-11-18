import { createContext, useContext } from 'react'

export const MockJobContext = createContext(null)

// { job, start(request) } — request: { kind, label, produce, inputKey?, apply, onCancel?, onDismiss? }
export function useMockJob() {
  return useContext(MockJobContext)
}

export const staleJobMessage = '준비하는 동안 입력이 바뀌었어요. 현재 내용을 덮어쓰지 않았습니다. 새 입력으로 다시 요청해 주세요.'

export const jobCopy = {
  'brand-drafts': ['답변에서 공방의 핵심을 찾고 있어요.', '서로 다른 브랜드 방향을 정리하고 있어요.', '비교할 초안 세 가지를 준비하고 있어요.'],
  'brand-layer': ['입력한 브랜드 기준을 확인하고 있어요.', '서로 다른 표현 방향을 살펴보고 있어요.', '직접 검토할 제안을 정리하고 있어요.'],
  design: ['확정한 브랜드 기준을 확인하고 있어요.', '서로 다른 디자인 방향을 살펴보고 있어요.', '비교할 시안 세 가지를 준비하고 있어요.'],
  composite: ['원본 사진과 선택한 컷을 확인하고 있어요.', '제품 보존 조건과 빛·배경 요청을 정리하고 있어요.', '비교 검수할 요청안을 준비하고 있어요.'],
  cutout: ['원본 사진을 확인하고 있어요.', '배경 분리 요청 조건을 정리하고 있어요.', '결과 확인 단계를 준비하고 있어요.'],
  checkpoint: ['이 단계의 답변을 모으고 있어요.', '다음 단계에서 쓸 내용을 묶고 있어요.', '읽고 확인할 정리 문서를 준비하고 있어요.'],
}
