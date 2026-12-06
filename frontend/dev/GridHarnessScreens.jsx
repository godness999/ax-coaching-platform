// UI-R1 검증 전용 하네스 화면. DEPTH v28 원본 fixture(docs/verification/ui-r0/fixtures-original.cjs)와 같은 문구·상태를
// 새 공통 그리드 부품으로 그려 원본과 같은 측정 함수로 비교한다. 제품 라우트·상태·API를 쓰지 않는다.
// 이벤트 연결 확인용으로 핸들러 호출을 window.__gridEvents에 남긴다.
import { useRef, useState } from 'react'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { GridContent, GridDescription, GridFieldStack, GridScreen, GridTitle } from '../src/components/grid/GridCanvas'
import GridNavigation from '../src/components/grid/GridNavigation'
import { QuestionProgress, TaskProgress } from '../src/components/grid/GridProgress'
import { DetailRow, GridAlert, GridBodyTools, GridButton, GridChoice, GridChoiceGrid, GridField, GridToolButton, MainFooterRow, TaskOption, TaskOptions } from '../src/components/grid/GridParts'
import { GridRefreshIcon } from '../src/components/grid/GridIcons'

const log = (name) => () => (window.__gridEvents ||= []).push(name)
const params = new URLSearchParams(location.search)
const state = params.get('state') || 'm-project-4'

const stages = ['작가 소개', '처음 이야기', '브랜드 정리', '상품과 사진', '디자인']
const stageItems = (current, clickable) => stages.map((title, index) => ({
  key: title, label: (index + 1) + '번째 과정: ' + title, title: title + '로 이동', current: index === current,
  onClick: clickable ? log('stage-' + index) : undefined,
}))

const body = '작은 색으로 깊어지는 일상\n\n손으로 완성한 칠보 고양이 팔찌입니다. 순동 위에 유약을 올리고 불에 구워 칠보 특유의 색을 담았습니다.\n\n길이를 조절할 수 있는 끈으로 일상에서 편하게 착용할 수 있습니다.\n\n소재: 순동 칠보, 끈\n가격: 38,000원\n제작 기간은 주문 전 문의해 주세요.'

function Where() {
  const location = useLocation()
  return <output id="harness-location" hidden>{location.pathname}</output>
}

function AboutZero() {
  const [name, setName] = useState('모아')
  const [field, setField] = useState('')
  return <GridScreen variant="question" template="form" canvasId="main-content">
    <QuestionProgress items={stageItems(0, true)} meta={{ title: '작가님 소개', position: '1 / 7' }} />
    <GridTitle>어떤 이름으로, 어떤 작업을 하고 계신가요?</GridTitle>
    <GridNavigation label="질문 이동" note="이름과 작업 분야만 알려주세요."
      previous={{ label: '이전으로', onClick: log('previous'), disabled: true }}
      next={{ label: '작품 이야기로', onClick: log('next') }} />
    <GridContent kind="form">
      <GridFieldStack>
        <GridField label="어떻게 불러드릴까요?" help="작가명이나 편한 호칭을 알려주세요." value={name} onChange={(event) => setName(event.target.value)} />
        <GridField label="주로 어떤 작업을 하시나요?" help="한 가지 분야로 딱 정하지 않으셔도 괜찮아요." placeholder="예: 칠보 공예" value={field} onChange={(event) => setField(event.target.value)} />
      </GridFieldStack>
    </GridContent>
  </GridScreen>
}

function StoryZero({ blocked }) {
  const [answer, setAnswer] = useState('')
  return <GridScreen variant="question" template="textarea" canvasId="main-content">
    <QuestionProgress items={stageItems(1, true)} meta={{ title: '처음 이야기', position: '1 / 5' }} />
    <GridTitle>칠보 공예 작업은 어떻게 시작하게 되셨나요?</GridTitle>
    <GridDescription>처음 관심을 갖게 된 순간이나 계기를 들려주세요.</GridDescription>
    <GridNavigation label="질문 이동" skip={{ label: '이 질문은 나중에 답할게요', onClick: log('skip') }}
      previous={{ label: '이전으로', onClick: log('previous') }}
      next={{ label: '다음으로', onClick: log('next'), disabled: blocked }} />
    <GridContent kind="textarea">
      <GridFieldStack>
        <GridField multiline label="시작한 이야기" value={answer} onChange={(event) => setAnswer(event.target.value)} />
      </GridFieldStack>
    </GridContent>
  </GridScreen>
}

function DirectionChoose() {
  const [picked, setPicked] = useState(null)
  const items = [['시작한 이유를 먼저', '첫 작업을 시작한 이야기입니다.', '작가의 출발점부터 전해요.'], ['만나는 사람을 먼저', '작품을 만나는 사람을 소개합니다.', '사용 장면부터 전해요.'], ['지키는 기준을 먼저', '지키고 싶은 제작 기준입니다.', '제작의 약속부터 전해요.']]
  return <GridScreen variant="question" template="choices" canvasId="main-content">
    <QuestionProgress items={stageItems(1, true)} meta={{ title: '처음 이야기', position: '방향 고르기' }} />
    <GridTitle>작가님의 이야기를 세 방향으로 정리했어요.</GridTitle>
    <GridNavigation label="질문 이동" note="작가님과 가장 가까운 소개 방향을 골라주세요."
      previous={{ label: '이전으로', onClick: log('previous') }}
      next={{ label: '다음으로', onClick: log('next'), disabled: picked === null }} />
    <GridContent kind="choices">
      <GridBodyTools>
        <GridToolButton tone="regenerate" onClick={log('regenerate')}><GridRefreshIcon />세 방향 다시 준비</GridToolButton>
        <GridToolButton onClick={log('evidence')}>이렇게 나온 근거</GridToolButton>
      </GridBodyTools>
      <GridChoiceGrid count={3} label="방향 선택">
        {items.map(([heading, text, reason], index) => <GridChoice key={heading} number={'방향 ' + (index + 1)} heading={heading} reason={reason}
          preview={<span style={{ display: 'grid', placeItems: 'center', minBlockSize: 120, fontSize: 16, lineHeight: '28px', textAlign: 'center' }}>{text}</span>}
          pressed={picked === index} onClick={() => { setPicked(index); log('choice-' + index)() }} />)}
      </GridChoiceGrid>
    </GridContent>
  </GridScreen>
}

function ProjectFour({ error }) {
  const [text, setText] = useState(body)
  const title = useRef(null)
  return <GridScreen variant="task" screen="editor" template="main-task" canvasId="main-content">
    <TaskProgress name="상세페이지 만들기" step={4} total={8} />
    <GridTitle ref={title}>본문을 작성해 볼까요?</GridTitle>
    <GridDescription>확인한 상품 자료와 선택한 구성을 바탕으로 내용을 다듬어요.</GridDescription>
    <GridNavigation label="작업 단계 이동" skip={{ label: '나중에 이어하기', to: '/work', onClick: log('exit') }}
      previous={{ label: '이전으로', onClick: log('previous') }}
      next={{ label: '내용 확인하기', onClick: log('next') }} />
    <GridContent>
      {error && <GridAlert>저장하지 못했어요. 입력한 내용은 그대로 있어요. 다시 저장해 주세요.</GridAlert>}
      <GridField multiline label="본문" value={text} onChange={(event) => setText(event.target.value)} />
      <GridButton onClick={log('regenerate')}>초안 다시 제안 받기</GridButton>
      <DetailRow label="구성과 사진 설정" onOpen={log('detail-open')}>
        <p>구성 방향과 사진 설정은 이 대화상자에서 확인해요.</p>
      </DetailRow>
    </GridContent>
  </GridScreen>
}

function ProjectOne() {
  const [name, setName] = useState('칠보 팔찌 소개 페이지')
  return <GridScreen variant="task" screen="writing" template="main-task" canvasId="main-content">
    <TaskProgress name="상세페이지 만들기" step={1} total={8} />
    <GridTitle>이 작업을 뭐라고 부를까요?</GridTitle>
    <GridDescription>나중에 작업 목록에서 쉽게 찾을 수 있는 이름이면 돼요.</GridDescription>
    <GridNavigation label="작업 단계 이동" skip={{ label: '나중에 이어하기', to: '/work', onClick: log('exit') }}
      previous={{ label: '이전으로', onClick: log('previous') }}
      next={{ label: '다음으로', onClick: log('next'), busy: params.has('busy') }} />
    <GridContent>
      <GridField label="작업 이름" value={name} onChange={(event) => setName(event.target.value)} />
    </GridContent>
  </GridScreen>
}

function Options() {
  const [picked, setPicked] = useState(0)
  return <GridScreen variant="task" screen="choices" template="main-task" canvasId="main-content">
    <TaskProgress name="상세페이지 만들기" step={3} total={8} />
    <GridTitle>이야기를 어떤 순서로 풀어볼까요?</GridTitle>
    <GridDescription>정리한 이야기를 바탕으로 페이지의 흐름을 정해요.</GridDescription>
    <GridNavigation label="작업 단계 이동" skip={{ label: '나중에 이어하기', to: '/work' }} previous={{ label: '이전으로', onClick: log('previous') }} next={{ label: '다음으로', onClick: log('next') }} />
    <GridContent>
      <TaskOptions count={3}>
        {[['소재와 쓰임을 먼저', '만든 재료와 쓰는 장면부터 보여줘요.'], ['작가의 이야기를 먼저', '시작한 이유로 마음을 열어요.'], ['구매 안내를 먼저', '가격과 배송을 먼저 알려줘요.']].map(([label, note], index) =>
          <TaskOption key={label} label={label} note={note} pressed={picked === index} onClick={() => { setPicked(index); log('option-' + index)() }} />)}
      </TaskOptions>
    </GridContent>
  </GridScreen>
}

function Footer() {
  return <div style={{ minBlockSize: '100dvh', padding: 40, background: 'linear-gradient(160deg,#1c2a31 0%,#23363e 55%,#30474f 100%)', display: 'grid', alignContent: 'end' }}>
    <MainFooterRow />
  </div>
}

const screens = {
  'o-about-0': <AboutZero />,
  'o-story-0': <StoryZero />,
  'o-story-0-blocked': <StoryZero blocked />,
  'o-direction-choose': <DirectionChoose />,
  'm-project-4': <ProjectFour />,
  'm-project-4-error': <ProjectFour error />,
  'm-project-1': <ProjectOne />,
  'm-options': <Options />,
  'm-footer': <Footer />,
}

export default function HarnessApp() {
  return <MemoryRouter initialEntries={['/harness']}>
    <Where />
    {screens[state] ?? <p>알 수 없는 상태: {state}</p>}
  </MemoryRouter>
}
