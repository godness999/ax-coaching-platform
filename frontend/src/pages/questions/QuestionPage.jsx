import { Link, useLocation } from 'react-router-dom'
import { getQuestionStage, questionStages } from '../../app/navigation'
import PageHeader from '../../components/common/PageHeader'
import FormField from '../../components/common/FormField'
import Button from '../../components/common/Button'
import LinkButton from '../../components/common/LinkButton'
import StatusBadge from '../../components/common/StatusBadge'
import styles from './QuestionPage.module.css'

const prompts = {
  about: ['어떤 이름으로, 어떤 작업을 하고 계신가요?', '이름과 작업 분야만 알려주세요.'],
  start: ['처음 이야기', '작업을 시작한 이야기부터 차근차근 정리해요.'],
  brand: ['브랜드 정리', '작가님의 생각을 일곱 가지 브랜드 기준으로 정리할 공간이에요.'],
  products: ['어떤 작품을 먼저 소개할까요?', '이름·소재·가격부터 정리해요. 사진은 나중에 올려도 됩니다.'],
  design: ['디자인', '색, 서체, 이름·로고, 사용할 곳, 스타일을 정리할 공간이에요.'],
}

export default function QuestionPage({ kind = 'stage', title: detailTitle }) {
  const { pathname } = useLocation()
  const index = getQuestionStage(pathname)
  const stage = questionStages[index]
  const complete = kind === 'complete'
  const checkpoint = kind === 'checkpoint'
  const [title, description] = complete
    ? ['완료 화면', '브랜드·상품·디자인을 정리한 뒤 관리 화면으로 이어질 공간이에요.']
    : checkpoint
      ? [stage.title + ' 정리·확인', '답변을 바탕으로 준비한 내용을 읽고 확인할 공간이에요.']
      : detailTitle ? [detailTitle, '이 단계의 본문과 모의 동작은 구현 예정이에요.'] : prompts[stage?.id] || ['문답', '구현 예정인 문답 화면이에요.']
  const previous = kind === 'detail'
    ? pathname.replace(/\/+$/, '').split('/').slice(0, -1).join('/')
    : complete ? '/questions/checkpoint/design' : checkpoint ? stage.path : index === 0 ? '/questions/welcome' : '/questions/checkpoint/' + questionStages[index - 1]?.id
  const next = complete ? '/home' : checkpoint ? questionStages[index + 1]?.path || '/questions/complete' : '/questions/checkpoint/' + stage?.id

  return <div className={styles.workspace}>
    <section className={styles.surface} aria-label={title}>
      <div className={styles.status}><StatusBadge>구현 예정</StatusBadge></div>
      <PageHeader title={title} description={description} centered />
      <p id="question-preview-note" className={styles.notice}>화면 구성 미리보기예요. 입력·저장·정리·확정은 아직 사용할 수 없어요. 아래 이동은 답변이나 완료 상태를 바꾸지 않아요.</p>
      {stage?.id === 'about' && kind === 'stage' && <div className={styles.fields}>
        <FormField label="어떻게 불러드릴까요?" help="작가명이나 편한 호칭을 알려주세요." placeholder="작가명 또는 호칭" required disabled aria-describedby="question-preview-note" />
        <FormField label="주로 어떤 작업을 하시나요?" help="한 가지 분야로 딱 정하지 않으셔도 괜찮아요." placeholder="작업 분야" required disabled aria-describedby="question-preview-note" />
      </div>}
      {stage?.id === 'start' && kind === 'stage' && <FormField label="작업을 시작한 이야기" multiline disabled placeholder="답변 입력은 다음 단계에서 연결할 예정이에요." aria-describedby="question-preview-note" />}
      {(checkpoint || complete) && <div className={styles.empty}>
        <p>{complete ? '아직 완료된 문답이나 확정된 결과물은 없어요.' : '아직 정리된 답변이 없어요.'}</p>
        <Button disabled aria-describedby="question-preview-note">{complete ? '결과물 내보내기' : '내용 확인하기'}</Button>
      </div>}
      <nav className={styles.actions} aria-label="문답 화면 미리보기 이동">
        <LinkButton to={previous}>이전 화면</LinkButton>
        <LinkButton to={next} variant="primary">{complete ? '관리 화면 미리보기' : '다음 화면 미리보기'}</LinkButton>
      </nav>
    </section>
    <nav className={styles.review} aria-label="문답 검토 경로">
      <Link to="/questions/welcome">소개</Link>
      {stage && <Link to={'/questions/checkpoint/' + stage.id}>이 단계 정리·확인</Link>}
      <Link to="/questions/complete">완료 화면</Link>
      <Link to="/home">관리 화면</Link>
    </nav>
  </div>
}
