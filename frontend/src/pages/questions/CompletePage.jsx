import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { checkpointAccepted, checkpointKeys, choiceText, latestResult, primaryProduct } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { managementDefaultPath } from '../../app/navigation'
import { brandFriendly, checkpointMeta, designFriendly } from '../../app/questionContent'
import Button from '../../components/common/Button'
import PageHeader from '../../components/common/PageHeader'
import StatusBadge from '../../components/common/StatusBadge'
import BrandSample from '../../components/questions/BrandSample'
import Dialog from '../../components/questions/Dialog'
import ExportDialog from '../../components/questions/ExportDialog'
import styles from './CompletePage.module.css'

// 진입 가드가 완료 조건(작가 정보·첫 방향·브랜드 7영역·상품 필수·디자인 5항목·5개 정리 확인)을 통과한 뒤에만 열린다.
export default function CompletePage() {
  const { data, store } = useOnboarding()
  const navigate = useNavigate()
  const [panel, setPanel] = useState(null)
  const product = primaryProduct(data)
  const photos = data.stages.products.items.reduce((sum, p) => sum + p.photos.filter((ph) => ph.assetId).length, 0)
  const brand = data.stages.brand.items
  const design = data.stages.design.items
  const exportable = data.results

  function toManagement() {
    store.update((d) => ({ ...d, mode: 'management', managementPath: d.managementPath || managementDefaultPath }))
    navigate(managementDefaultPath)
  }

  return <section className={styles.finish} aria-labelledby="complete-title">
    <div className={styles.check} aria-hidden="true">✓</div>
    <PageHeader title="브랜드를 사용할 준비가 되었어요." description="질문에서 정한 기준과 자료는 관리 화면에서도 그대로 이어집니다. 이 브라우저에 시연용으로 저장돼요." centered />
    <ol className={styles.list}>
      <li><span className={styles.index}>01</span><div>
        <h2 id="complete-title">브랜드 문서</h2>
        <p>일곱 가지 기준으로 정리한 문장과 말투 · {latestResult(data, 'brand-document') ? '확정 v' + latestResult(data, 'brand-document').version : '확정본 없음'}</p>
        <details><summary>확정한 일곱 영역 보기</summary><dl>{brand.map((item, i) => <div key={i}><dt>{brandFriendly[i]}</dt><dd>{choiceText(item)}</dd></div>)}</dl></details>
      </div></li>
      <li><span className={styles.index}>02</span><div>
        <h2>상품·사진</h2>
        <p>{data.stages.products.items.length}개 상품 · {photos ? '제품 사진 ' + photos + '장 등록됨' : '사진은 나중에 추가할 수 있어요'}</p>
        {product && <p className={styles.detail}>{product.name} · {product.material} · {Number(product.price).toLocaleString('ko-KR')}원</p>}
      </div></li>
      <li><span className={styles.index}>03</span><div>
        <h2>디자인 시스템</h2>
        <p>색·타이포그래피·심벌·판형·스타일 기준</p>
        <p className={styles.detail}>{design.map((item, i) => designFriendly[i] + ': ' + (item.candidates[item.selected]?.title || '')).join(' · ')}</p>
      </div></li>
    </ol>
    <ul className={styles.checkpoints} aria-label="단계 정리 확인 상태">
      {checkpointKeys.map((key) => <li key={key}><StatusBadge tone={checkpointAccepted(key, data) ? undefined : 'attention'}>{checkpointMeta[key].label} · {checkpointAccepted(key, data) ? '확인 완료' : '다시 확인 필요'}</StatusBadge></li>)}
    </ul>
    <div className={styles.actions}>
      <Button variant="secondary" onClick={() => setPanel('sample')}>견본 확인</Button>
      <Button variant="secondary" onClick={() => setPanel('brand-document')}>브랜드 문서 내보내기</Button>
      <Button onClick={toManagement}>관리 화면으로 이동</Button>
    </div>
    {panel === 'sample' && <Dialog title="확정 스타일 견본" wide onClose={() => setPanel(null)} actions={<>
      <Button variant="secondary" onClick={() => setPanel('design-system')}>디자인 자산 내보내기</Button>
      <Button onClick={() => setPanel(null)}>닫기</Button>
    </>}>
      <p>확정한 문구와 디자인 선택으로 조립한 프로필 견본이에요. 플랫폼 화면의 색은 바뀌지 않아요.</p>
      <BrandSample data={data} />
    </Dialog>}
    {(panel === 'brand-document' || panel === 'design-system') && <ExportDialog results={exportable} initialSource={panel} onClose={() => setPanel(null)} />}
  </section>
}
