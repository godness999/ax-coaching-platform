import Button from '../../components/common/Button'
import { QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import WorkFocusShell from '../../components/work/WorkFocusShell'

export default function ProductSurface({ flow, title, use, label, top, children, wide, step = 0, total = 6, screen, back, next }) {
  if (flow.managed) return <WorkFocusShell name={total === 4 ? '사진 준비' : '상품·사진 준비'} title={title}
    description={use} step={step} total={total} screen={screen} focusKey={flow.path} back={back} next={next}
    exitTo={flow.exit} onExit={() => flow.leave(flow.exit)}>
    {top && <div>{top}</div>}
    {children}
  </WorkFocusShell>

  return <QuestionSurface title={title} use={use} label={label} top={top} wide={wide}>
    {children}
    {(back || next) && <QuestionNav endOnly={!back} label={total === 4 ? '사진 이동' : undefined}>
      {back && <Button variant="secondary" onClick={back.onClick}>{back.label}</Button>}
      {next && <Button type={next.type} disabled={next.disabled} onClick={next.onClick}>{next.label}</Button>}
    </QuestionNav>}
  </QuestionSurface>
}
