import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { customerSalesPath, salesChannels } from '../../app/salesChannels'
import { DesignIcon } from '../../components/studio/StudioIcons'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import { Summary, WorkDocumentPaper } from '../../components/work/WorkFocusParts'
import WorkIcon from '../../components/work/WorkIcons'
import focus from '../../components/work/WorkFocus.module.css'
import { SalesChartEmpty } from './SalesPage'
import styles from './StudioPreparationPage.module.css'

const kinds = [
  { label: '판매 기록', description: '확인한 주문과 주문 금액을 살펴봐요.', icon: 'sales' },
  { label: '고객 반응', description: '고객 원문과 답변을 기다리는 문의를 확인해요.', icon: 'customer' },
]
const periods = ['이번 달', '최근 6개월', '수집된 전체 기간']
const channels = ['통합', ...salesChannels.map(({ name }) => name)]
const actions = [
  { label: '리포트 파일로 받기', description: '기록 조회와 파일 생성이 연결되면 받을 수 있어요.', icon: 'download', disabled: true },
  { label: '고객 반응 살펴보기', description: '고객 원문과 문의를 확인하는 화면으로 이동해요.', icon: 'customer', path: customerSalesPath },
  { label: '소개 자료 만들기', description: '공방의 작품을 소개할 자료를 준비해요.', icon: 'document', path: '/work/new' },
]

function ReportOptions({ options, selected, onSelect, label, tiles = false }) {
  return <div className={tiles ? styles.reportTiles : focus.options} role="group" aria-label={label}>
    {options.map(({ label: name, description, icon, disabled }) => <button key={name} className={focus.option + ' ' + styles.reportOption}
      type="button" aria-pressed={selected === name} disabled={disabled} onClick={() => onSelect(name)}>
      <span className={focus.optionMain}>
        {icon && <DesignIcon className={styles.stepIcon} kind={icon} />}
        <span className={focus.optionCopy}><strong>{name}</strong>{description && <small>{description}</small>}</span>
        <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
      </span>
    </button>)}
  </div>
}

export default function GrowthReportPage() {
  const navigate = useNavigate()
  const [step, setStep] = useState(0)
  const [kind, setKind] = useState(kinds[0].label)
  const [period, setPeriod] = useState(periods[2])
  const [channel, setChannel] = useState(channels[0])
  const [action, setAction] = useState('')
  const sales = kind === kinds[0].label
  const exitTo = '/growth/sales'
  const titles = ['어떤 기록을 살펴볼까요?', sales ? '어느 기간을 볼까요?' : '어느 채널의 반응을 볼까요?', sales ? '판매 기록을 살펴봐요.' : '고객이 남긴 이야기를 살펴봐요.', '다음에는 무엇을 할까요?']
  const descriptions = ['판매 기록과 고객 반응 중 하나를 골라 주세요.',
    sales ? '주문 기록을 확인할 기간을 선택해 주세요.' : '리뷰와 문의를 채널별로 살펴볼 수 있어요.',
    '기록 조회는 아직 연결되지 않았어요.', '필요한 화면으로 이동할 수 있어요.']
  const nextAction = actions.find(({ label }) => label === action)?.path

  return <WorkFocusShell name="기록 리포트" step={step} total={4} title={titles[step]} description={descriptions[step]}
    focusKey={step} exitTo={exitTo} exitLabel="판매 기록으로"
    back={{ label: step === 0 ? '판매 기록으로' : '이전', onClick: () => step === 0 ? navigate(exitTo) : setStep(step - 1) }}
    next={{ label: ['다음으로', '기록 확인하기', '다음에 할 일 보기', '선택한 작업으로'][step],
      disabled: step === 3 && !nextAction, onClick: () => step === 3 ? navigate(nextAction) : setStep(step + 1) }}>
    {step === 0 && <ReportOptions options={kinds} selected={kind} onSelect={setKind} label="기록 유형" tiles />}
    {step === 1 && <ReportOptions options={(sales ? periods : channels).map((label) => ({ label, icon: sales ? 'calendar' : undefined }))}
      selected={sales ? period : channel} onSelect={sales ? setPeriod : setChannel} label={sales ? '조회 기간' : '조회 채널'} />}
    {step === 2 && <WorkDocumentPaper label={kind}>
      <div className={styles.reportPaper}>
        <Summary rows={sales ? [['확인된 주문', '미연동'], ['주문 금액', '—'], ['기간', period]]
          : [['고객 원문', '미연동'], ['답변할 문의', '미연동'], ['채널', channel]]} />
        {sales ? <SalesChartEmpty period={period} /> : <div className={styles.focusNote}>
          <p>고객 원문과 문의 내용을 조회할 수 있도록 준비 중이에요.</p>
        </div>}
      </div>
    </WorkDocumentPaper>}
    {step === 3 && <ReportOptions options={actions} selected={action} onSelect={setAction} label="기록 활용" />}
  </WorkFocusShell>
}
