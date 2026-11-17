import PageHeader from '../components/common/PageHeader'
import LinkButton from '../components/common/LinkButton'
import Card from '../components/common/Card'
import StatusBadge from '../components/common/StatusBadge'
import styles from './HomePage.module.css'

export default function HomePage() {
  return <>
    <PageHeader title="안녕하세요, 작가님." description="오늘 필요한 일부터 차근차근 이어가세요." eyebrow="나의 작업 공간"
      actions={<LinkButton to="/work" variant="primary">＋ 새 작업 둘러보기</LinkButton>} />
    <div className={styles.grid}>
      <Card bento className={styles.tasks} aria-labelledby="tasks-title">
        <div className={styles.cardHeader}><div><p className={styles.eyebrow}>YOUR NEXT STEP</p><h2 id="tasks-title">지금 할 일</h2></div><StatusBadge tone="pending">미리보기</StatusBadge></div>
        <div className={styles.taskRow}><div><h3>작가님의 이야기부터</h3><p>브랜드 첫 문답부터 정리해요.</p></div><LinkButton to="/questions/about">문답 둘러보기</LinkButton></div>
        <p className={styles.taskNote}>답변을 바탕으로 필요한 일을 이어갈 공간이에요.<br />아직 등록된 작업이나 확정된 브랜드 자료는 없어요.</p>
      </Card>
      <Card bento tone="inverse" className={styles.goal} aria-labelledby="goal-title">
        <h2 id="goal-title" className={styles.eyebrow}>이번 달 판매 목표</h2>
        <p className={styles.number}>— <span>/ 목표 미정</span></p>
        <div className={styles.progress} aria-hidden="true" />
        <p>판매 데이터 미연결</p>
        <LinkButton to="/growth/sales" variant="inverse">판매 분석 보기</LinkButton>
      </Card>
      <Card bento className={styles.schedule} aria-labelledby="schedule-title">
        <p className={styles.eyebrow}>다가오는 일정</p><h2 id="schedule-title">미리 준비할 일</h2>
        <p>아직 등록된 일정이 없어요.</p><LinkButton to="/work/calendar">전체 일정</LinkButton>
      </Card>
      <Card bento tone="sage" className={styles.channel} aria-labelledby="channel-title">
        <p className={styles.eyebrow}>채널 연결</p><h2 id="channel-title">판매 흐름을 한곳에</h2>
        <p>주문·반응·문의 데이터를 연결해 다음 할 일을 확인할 공간이에요.</p><LinkButton to="/settings/channels">채널과 혜택 보기</LinkButton>
      </Card>
      <Card bento tone="brown" className={styles.news} aria-labelledby="news-title">
        <StatusBadge tone="attention">지원사업 · 소식</StatusBadge><h2 id="news-title">다음 기회를 준비해요.</h2>
        <p>지역의 지원사업과 행사 정보를 확인할 공간이에요. 현재 공고는 연결되지 않았어요.</p><LinkButton to="/growth/opportunities">기회 살펴보기</LinkButton>
      </Card>
    </div>
  </>
}
