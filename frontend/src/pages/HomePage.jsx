import { Link } from 'react-router-dom'
import PageHeader from '../components/common/PageHeader'
import LinkButton from '../components/common/LinkButton'
import Icon from '../components/common/Icon'
import styles from './HomePage.module.css'

const shortcuts = [
  { to: '/profile', icon: 'profile', title: '공방·브랜드', description: '공방의 이야기와 브랜드의 말투를 담을 공간이에요.' },
  { to: '/products', icon: 'collection', title: '상품·글', description: '상품의 특징을 정리하고 소개글로 이어갈 공간이에요.' },
  { to: '/funding', icon: 'file', title: '펀딩 준비', description: '상품별 목표와 리워드, 배송 계획을 준비할 공간이에요.' },
]

export default function HomePage() {
  return (
    <>
      <PageHeader title="홈" description="만드는 일에 담긴 가치를, 전하는 이야기로 이어가세요." />
      <div className={styles.grid}>
        <section className={styles.start} aria-labelledby="start-title">
          <span className={styles.eyebrow}>이야기의 시작</span>
          <h2 id="start-title">정성껏 만든 상품,<br />그 이야기를 전해요.</h2>
          <p>공방과 상품의 정보를 바탕으로<br />나만의 상품 소개글을 준비하는 공간, IEUM.</p>
          <LinkButton to="/products" light>상품 소개글 시작하기 <Icon name="next" /></LinkButton>
          <span className={styles.notice}>글 작성 기능은 준비 중이에요.</span>
        </section>
        <section className={styles.guide} aria-labelledby="guide-title">
          <span className={styles.eyebrow}>IEUM 이용 안내</span>
          <h2 id="guide-title">정보에서 글까지,<br />차근차근 이어지는 작업</h2>
          <ol className={styles.steps}>
            <li><span aria-hidden="true">01</span><div><h3>공방과 상품을 담고</h3><p>직접 확인한 정보로 이야기의 바탕을 만들어요.</p></div></li>
            <li><span aria-hidden="true">02</span><div><h3>소개글을 다듬고</h3><p>AI 초안을 바탕으로 내 표현을 더하고 검토해요.</p></div></li>
            <li><span aria-hidden="true">03</span><div><h3>확정한 글을 다시 만나고</h3><p>완성한 소개글을 저장하고 이어서 살펴봐요.</p></div></li>
          </ol>
          <p className={styles.guideNote}>앞으로 제공할 작업 흐름이에요. 지금은 아래 메뉴에서 각 공간의 안내를 확인할 수 있어요.</p>
        </section>
      </div>
      <section className={styles.shortcuts} aria-labelledby="shortcut-title">
        <h2 id="shortcut-title">나의 작업 공간 둘러보기</h2>
        <div className={styles.cards}>
          {shortcuts.map(({ to, icon, title, description }) => (
            <Link key={to} to={to} className={styles.card}>
              <div className={styles.cardTop}><Icon name={icon} /><span>준비 중</span></div>
              <h3>{title}</h3>
              <p>{description}</p>
              <span className={styles.cardAction}>공간 안내 보기 <Icon name="next" /></span>
            </Link>
          ))}
        </div>
      </section>
    </>
  )
}
