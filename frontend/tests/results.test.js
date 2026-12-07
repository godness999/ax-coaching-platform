import assert from 'node:assert/strict'
import test from 'node:test'
import { listResults, readResultHistory } from '../src/services/api/results.js'

// W2-7: D-RS-01 목록에는 문답 결과물(resultSource 있음)과 확정한 상품 소개글(resultSource null)이 함께 온다.
const onboarding = (id, source, version = 1) => ({
  resultId: id, documentId: '40' + id, resultSource: source, documentType: 'BRAND_DOCUMENT', title: '브랜드 문서', version, body: '본문 ' + id,
  confirmedAt: '2026-12-07T01:00:00.000000Z', sourceType: 'COMPOSED', productId: null, workProjectId: null, latestConfirmed: true,
})
const description = (id, doc, version, patch = {}) => ({
  resultId: id, documentId: doc, resultSource: null, documentType: 'PRODUCT_DESCRIPTION', title: '소개글', version, body: '소개 본문 ' + id,
  confirmedAt: '2026-12-07T02:00:00.000000Z', sourceType: 'MANUAL_EDIT', productId: '7', workProjectId: '9', latestConfirmed: false, ...patch,
})
const page = (items) => ({ items, page: 0, size: 100, totalElements: String(items.length), totalPages: items.length ? 1 : 0, hasNext: false })
const transport = (items, onGet) => ({ getJson: async (path) => { onGet?.(path); return { data: page(items) } } })

test('product description rows keep a null source and are told apart by document', async () => {
  const rows = await listResults(transport([onboarding('1', 'BRAND_DOCUMENT'), description('2', '50', 1), description('3', '51', 1), description('4', '50', 2, { latestConfirmed: true, sourceType: 'REVIEW_APPLIED' })]))
  assert.deepEqual(rows.map((r) => r.type), ['브랜드 문서', '상품 소개글', '상품 소개글', '상품 소개글'])
  assert.deepEqual(rows.map((r) => r.source), ['BRAND_DOCUMENT', null, null, null])
  assert.equal(rows[1].text, '소개 본문 2')
  assert.equal(rows[1].documentId, '50')
  assert.equal(rows[2].documentId, '51')
  assert.equal(rows[3].version, 2)
})

test('a description row with a fake source or a missing link is rejected', async () => {
  for (const bad of [
    description('2', '50', 1, { resultSource: 'BRAND_DOCUMENT' }), description('2', '50', 1, { productId: null }), description('2', '50', 1, { workProjectId: null }),
    description('2', '50', 1, { sourceType: 'COMPOSED' }), description('2', '50', 1, { latestConfirmed: 'yes' }),
  ]) await assert.rejects(listResults(transport([bad])))
  await assert.rejects(listResults(transport([{ ...onboarding('1', null) }])), 'an onboarding row still needs its source')
})

test('a source filter never accepts a description row', async () => {
  let asked
  await assert.rejects(listResults(transport([description('2', '50', 1)], (p) => { asked = p }), 'BRAND_DOCUMENT'))
  assert.match(asked, /\?resultSource=BRAND_DOCUMENT&page=0/)
})

test('history compares only onboarding rows with the heads', async () => {
  const rows = [onboarding('1', 'BRAND_DOCUMENT'), description('2', '50', 1, { latestConfirmed: true })]
  const heads = [{ resultSource: 'BRAND_DOCUMENT', latestResultId: '1', latestVersion: 1 }]
  const history = await readResultHistory(transport(rows), heads)
  assert.equal(history.results.length, 2)
  assert.deepEqual(history.heads, heads)
  await assert.rejects(readResultHistory(transport(rows), [{ resultSource: 'BRAND_DOCUMENT', latestResultId: '9', latestVersion: 1 }]))
})
