import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { checkpointKeys, choiceText } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { managementDefaultPath } from '../../app/navigation'
import { brandFriendly, checkpointMeta, designFriendly } from '../../app/questionContent'
import BrandSample from '../../components/questions/BrandSample'
import BrandExportDialog from '../../components/questions/BrandExportDialog'
import Dialog from '../../components/questions/Dialog'
import Button from '../../components/common/Button'
import PageHeader from '../../components/common/PageHeader'
import StatusBadge from '../../components/common/StatusBadge'
import styles from './CompletePage.module.css'

// 진입 가드가 완료 조건(작가 정보·첫 방향·브랜드 7영역·상품 필수·디자인 5항목·5개 정리 확인)을 통과한 뒤에만 열린다.
export default function CompletePage() {
  const { data } = useOnboarding()
  const [exporting, setExporting] = useState(false)
  const navigate = useNavigate()
  const [sampleOpen, setSampleOpen] = useState(false)
  const product = data.products.find(p => p.productId === data.primaryProductId)
  const photos = data.stages.products.items.reduce((sum, p) => sum + p.photos.length, 0)
  const brand = data.stages.brand.items
  const design = data.stages.design.items
  const brandHead = data.resultHeads.find(h => h.resultSource === 'BRAND_DOCUMENT')

  // 완료한 작가님의 관리 시작점은 제작(/work)이다. 이동 상태(mode·managementPath)를 따로 저장하지 않는다.
  function toManagement() {
    navigate(managementDefaultPath)
  }

  return <section className={styles.finish} aria-labelledby="complete-title">
    <div className={styles.check} aria-hidden="true">✓</div>
    <PageHeader title="브랜드를 사용할 준비가 되었어요." description="질문에서 정한 기준과 자료는 관리 화면에서도 그대로 이어집니다." centered />
    <ol className={styles.list}>
      <li><span className={styles.index}>01</span><div>
        <h2 id="complete-title">브랜드 문서</h2>
        <p>일곱 가지 기준으로 정리한 문장과 말투 · {brandHead ? '확정 v' + brandHead.latestVersion : '확정본 없음'}</p>
        <details><summary>확정한 일곱 영역 보기</summary><dl>{brand.map((item, i) => <div key={i}><dt>{brandFriendly[i]}</dt><dd>{choiceText(item)}</dd></div>)}</dl></details>
      </div></li>
      <li><span className={styles.index}>02</span><div>
        <h2>상품·사진</h2>
        <p>{data.stages.products.items.length}개 상품 · {photos ? '제품 사진 ' + photos + '장 등록됨' : '사진은 나중에 추가할 수 있어요'}</p>
        {product && <p className={styles.detail}>{product.name} · {product.material} · {product.price}원</p>}
      </div></li>
      <li><span className={styles.index}>03</span><div>
        <h2>디자인 시스템</h2>
        <p>색·타이포그래피·심벌·판형·스타일 기준</p>
        <p className={styles.detail}>{design.map((item, i) => designFriendly[i] + ': ' + (item.candidates[item.selected]?.title || '')).join(' · ')}</p>
      </div></li>
    </ol>
    <ul className={styles.checkpoints} aria-label="단계 정리 확인 상태">
      {checkpointKeys.map((key) => <li key={key}><StatusBadge tone={(data.stageStatus[key].checkpointStatus === 'ACCEPTED') ? undefined : 'attention'}>{checkpointMeta[key].label} · {(data.stageStatus[key].checkpointStatus === 'ACCEPTED') ? '확인 완료' : '다시 확인 필요'}</StatusBadge></li>)}
    </ul>
    <div className={styles.actions}>
      <Button variant="secondary" onClick={() => setSampleOpen(true)}>견본 확인</Button>
      <Button variant="secondary" disabled={!brandHead} onClick={() => setExporting(true)}>브랜드 문서 내보내기</Button>
      <Button onClick={toManagement}>관리 화면으로 이동</Button>
    </div>
    {exporting && brandHead && <BrandExportDialog head={brandHead} onClose={() => setExporting(false)} />}
    {sampleOpen && <Dialog title="확정 스타일 견본" wide onClose={() => setSampleOpen(false)}
      actions={<Button onClick={() => setSampleOpen(false)}>닫기</Button>}>
      <BrandSample data={data} />
    </Dialog>}
  </section>
}
