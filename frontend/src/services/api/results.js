import { getOnboarding, requireField, validDescriptionResult, validResultVersion } from './onboarding.js'
import { readPages } from './pages.js'

const labels = { BRAND_DOCUMENT: '브랜드 문서', DESIGN_ASSET: '디자인 자산', STAGE_SUMMARY: '단계 정리', PRODUCT_DESCRIPTION: '상품 소개글' }

// D-RS-01 한 줄을 화면 값으로 바꾼다. 문답 결과(resultSource 있음)와 상품 소개글(W2-7, resultSource null)을 구분해 검증하며,
// 상품 소개글에 가짜 출처를 만들지 않는다. 소개글은 documentId로 문서를 구분한다(버전 번호·제목이 같아도 다른 문서일 수 있다).
function listedResult(dto, source) {
  const description = dto?.documentType === 'PRODUCT_DESCRIPTION'
  requireField(description ? validDescriptionResult(dto) && !source : validResultVersion(dto) && Object.hasOwn(labels, dto.documentType) && (!source || dto.resultSource === source))
  return { ...dto, id: dto.resultId, source: dto.resultSource, type: labels[dto.documentType], text: dto.body, at: dto.confirmedAt }
}

export function listResults(transport, source) {
  return readPages(transport, '/api/results' + (source ? '?resultSource=' + encodeURIComponent(source) : ''), dto => listedResult(dto, source))
}

// 문답을 연 뒤 다른 탭에서 새 버전을 확정했을 수 있다. 두 조회의 시점이
// 다르면 서버 머리 정보를 다시 읽고, 일치한 버전만 최신으로 표시한다.
// 머리 정보(resultHeads)는 문답 결과만 다루므로 상품 소개글 행은 이 비교에서 뺀다(소개글의 최신 확정본은 행의 latestConfirmed).
export async function readResultHistory(transport, knownHeads) {
  const results = await listResults(transport)
  const newest = new Map()
  for (const row of results) {
    if (row.source === null) continue
    if (!newest.has(row.source) || row.version > newest.get(row.source).version) newest.set(row.source, row)
  }
  const matches = heads => [...newest.values()].every(row =>
    heads.some(h => h.resultSource === row.source && h.latestResultId === row.id && h.latestVersion === row.version))
  const heads = matches(knownHeads) ? knownHeads : (await getOnboarding(transport)).resultHeads
  if (!matches(heads)) throw new Error('결과물 버전이 바뀌었어요. 다시 불러와 주세요.')
  return { results, heads }
}
