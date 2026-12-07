// UI-1B 격리 하네스: 공통 컴포넌트를 기본·온보딩·MAIN 범위에 각각 렌더링한다(제품 화면·API·AI 호출 없음).
import { useState } from 'react'
import { createRoot } from 'react-dom/client'
import { MemoryRouter } from 'react-router-dom'
import '@src/index.css'
import Button from '@src/components/common/Button'
import LinkButton from '@src/components/common/LinkButton'
import FormField from '@src/components/common/FormField'
import Card from '@src/components/common/Card'
import StatusBadge from '@src/components/common/StatusBadge'
import PageHeader from '@src/components/common/PageHeader'
import BrandLogo from '@src/components/brand/BrandLogo'
import Dialog from '@src/components/questions/Dialog'
import JobDialog from '@src/components/questions/JobDialog'
import { StudioPage, Panel, ActionLink, EmptyState, PendingAction, Pill, Poster } from '@src/components/studio/StudioParts'

window.__calls = { cancel: 0, retry: 0, dismiss: 0, close: 0, clicks: 0 }
const bump = (k) => () => { window.__calls[k] += 1 }
const longText = (text, n) => Array.from({ length: n }, () => text).join('')

function Showcase({ id, theme, dialogTheme }) {
  const [dialog, setDialog] = useState(false)
  const [job, setJob] = useState(null)
  const [pw, setPw] = useState(false)
  return <section id={id} data-depth-theme={theme} style={{ background: 'var(--surface-app)', color: 'var(--text-primary)', padding: 24, display: 'grid', gap: 20 }}>
    <PageHeader title={id + ' 제목'} description="설명 문구입니다." actions={<Button id={id + '-act'} variant="secondary" onClick={bump('clicks')}>머리말 동작</Button>} />
    <div id={id + '-buttons'} style={{ display: 'flex', flexWrap: 'wrap', gap: 12 }}>
      <Button id={id + '-primary'} variant="primary" onClick={bump('clicks')}>주요</Button>
      <Button id={id + '-secondary'} variant="secondary">보조</Button>
      <Button id={id + '-quiet'} variant="quiet">조용한</Button>
      <Button id={id + '-danger'} variant="danger">삭제</Button>
      <Button id={id + '-disabled'} variant="primary" disabled>비활성</Button>
      <Button id={id + '-busy'} variant="primary" aria-busy="true">처리 중</Button>
      <Button id={id + '-small'} variant="secondary" size="small">작게</Button>
      <LinkButton id={id + '-link'} to="/visited-target" variant="primary"><span>링크</span><svg id={id + '-arrow'} width="16" height="16" viewBox="0 0 16 16" aria-hidden="true"><path d="M2 8h10M8 4l4 4-4 4" stroke="currentColor" fill="none" strokeWidth="2" /></svg></LinkButton>
      <LinkButton id={id + '-link2'} to="/other" variant="secondary">보조 링크</LinkButton>
    </div>
    <div id={id + '-fields'} style={{ display: 'grid', gap: 16, maxInlineSize: 420 }}>
      <FormField id={id + '-f-basic'} label="이름" help="도움말 문구" placeholder="입력해 주세요" required />
      <FormField id={id + '-f-value'} label="값 있음" defaultValue="입력된 값" />
      <FormField id={id + '-f-error'} label="오류" defaultValue="잘못된 값" error={'이 값은 사용할 수 없어요. ' + longText('긴 오류 문구가 좁은 화면에서도 줄바꿈되어 읽히는지 확인합니다. ', 2)} />
      <FormField id={id + '-f-readonly'} label="읽기 전용" defaultValue="읽기만 가능" readOnly />
      <FormField id={id + '-f-disabled'} label="비활성" defaultValue="수정 불가" disabled />
      <FormField id={id + '-f-pw'} label="비밀번호" type={pw ? 'text' : 'password'} defaultValue="secret-secret-1"
        endAction={<button id={id + '-pw-toggle'} type="button" aria-pressed={pw} onClick={() => setPw(!pw)} style={{ position: 'absolute', insetBlockStart: 0, insetInlineEnd: 0, blockSize: 44, inlineSize: 44 }}>{pw ? '숨김' : '보기'}</button>} />
      <FormField id={id + '-f-text'} label="긴 글" multiline defaultValue={'줄바꿈 입력\n두 번째 줄 ' + longText('x', 80)} />
    </div>
    <div id={id + '-cards'} style={{ display: 'grid', gap: 12, gridTemplateColumns: 'repeat(auto-fit,minmax(150px,1fr))' }}>
      <Card id={id + '-card'}><h3>기본 카드</h3><p>설명</p></Card>
      <Card id={id + '-card-sel'} data-selectable tabIndex={0}><h3>선택 카드</h3></Card>
      <Card id={id + '-card-on'} data-selectable data-selected="true" tabIndex={0}><h3>선택됨</h3></Card>
      <Card id={id + '-card-off'} aria-disabled="true"><h3>비활성</h3></Card>
      <Card id={id + '-card-sage'} tone="sage"><h3>세이지</h3></Card>
      <Card id={id + '-card-brown'} tone="brown"><h3>브라운</h3></Card>
    </div>
    <div id={id + '-badges'} style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
      {['neutral', 'pending', 'attention', 'success', 'danger', 'ai'].map((t) => <StatusBadge key={t} tone={t}>{t === 'success' ? '저장 완료' : t === 'danger' ? '저장 실패' : t === 'ai' ? 'AI 처리 중' : t}</StatusBadge>)}
    </div>
    <div id={id + '-studio'}><StudioPage title="관리 공통" description="관리 화면 공통 부품" docTitle={id}>
      <div style={{ display: 'grid', gap: 12, maxInlineSize: 520 }}>
        <Panel title="패널 제목" titleId={id + '-panel-t'} action={<Pill>준비 중</Pill>}><p>패널 설명</p><ActionLink to="/x" kind="primary">이동</ActionLink></Panel>
        <PendingAction noteId={id + '-pa-note'} note="아직 연결되지 않았어요." kind="primary">발행하기</PendingAction>
        <EmptyState title="아직 자료가 없어요" description="자료가 생기면 여기에 보여요." />
        <Poster brand="견본" text="견본 문장" field="CRAFT" />
      </div>
    </StudioPage></div>
    <div style={{ display: 'flex', gap: 24, alignItems: 'center', flexWrap: 'wrap' }}>
      <span id={id + '-logo-auto'}><BrandLogo to="/work" /></span>
      <span id={id + '-logo-dark'}><BrandLogo to="/" tone="dark" /></span>
      <span id={id + '-logo-light'}><BrandLogo to="/" inverse /></span>
    </div>
    <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap' }}>
      <Button id={id + '-open-dialog'} variant="secondary" onClick={() => setDialog(true)}>대화상자 열기</Button>
      <Button id={id + '-open-run'} variant="secondary" onClick={() => setJob({ kind: 'choice', label: '첫 방향', phase: 1, status: 'running' })}>처리 열기</Button>
      <Button id={id + '-open-fail'} variant="secondary" onClick={() => setJob({ kind: 'choice', label: '첫 방향', phase: 0, status: 'failed', message: longText('일시적인 오류로 멈췄어요. 긴 실패 안내 문구가 줄바꿈되는지도 확인합니다. ', 2) })}>실패 열기</Button>
    </div>
    {dialog && <Dialog theme={dialogTheme} title={id + ' 대화상자'} onClose={() => { bump('close')(); setDialog(false) }} actions={<><Button variant="secondary" onClick={() => setDialog(false)}>취소</Button><Button onClick={() => setDialog(false)}>확인</Button></>}>
      <p>대화상자 본문입니다. {longText('긴 내용 ', 60)}</p>
      <FormField label="안쪽 입력" defaultValue="값" />
    </Dialog>}
    {job && <JobDialog theme={dialogTheme} job={job}
      onCancel={() => { bump('cancel')(); setJob(null) }} onRetry={() => { bump('retry')(); setJob({ ...job, status: 'running' }) }} onDismiss={() => { bump('dismiss')(); setJob(null) }} />}
  </section>
}

createRoot(document.getElementById('root')).render(<MemoryRouter>
  <Showcase id="legacy" />
  <Showcase id="onb" theme="onboarding" />
  <Showcase id="main" theme="main" />
  <Showcase id="explicit" dialogTheme="main" />
  <section data-depth-theme="main" style={{ padding: 24 }}><Showcase id="nested" dialogTheme="legacy" /></section>
</MemoryRouter>)
