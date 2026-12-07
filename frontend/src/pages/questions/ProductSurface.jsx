import Button from '../../components/common/Button'
import { QuestionSurface } from '../../components/questions/QuestionParts'
import WorkFocusShell from '../../components/work/WorkFocusShell'

export default function ProductSurface({ flow, title, use, label, children, wide, step = 0, total = 6, screen, back, next, kind, alerts, skip }) {
  if (flow.managed) return <WorkFocusShell name={total === 4 ? '사진 준비' : '상품·사진 준비'} title={title}
    description={use} step={step} total={total} screen={screen} focusKey={flow.path} back={back} next={next}
    exitTo={flow.exit} onExit={() => flow.leave(flow.exit)}>
    {skip && <div><Button variant="quiet" size="small" onClick={skip.onClick}>{skip.label}</Button></div>}
    {children}
  </WorkFocusShell>

  // UI-R2: 문답 안의 상품·사진 화면은 원본 슬롯 배치. back·next({ label, onClick, disabled, type })는 원형 화살표가 되고 top은 가운데 건너뛰기가 된다.
  return <QuestionSurface title={title} use={use} label={label} kind={kind ?? (wide ? 'review' : 'form')} navLabel={total === 4 ? '사진 이동' : '질문 이동'}
    skip={skip} previous={back} next={next} alerts={alerts}>
    {children}
  </QuestionSurface>
}
