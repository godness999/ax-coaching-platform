import logo from '../../assets/brand/depth-logo.svg'
import symbol from '../../assets/brand/depth-symbol.svg'
import PageHeader from '../../components/common/PageHeader'
import LinkButton from '../../components/common/LinkButton'
import styles from './WelcomePage.module.css'

export default function WelcomePage() {
  return <div className={styles.welcome}>
    <div className={styles.splash} aria-hidden="true"><div className={styles.brand}>
      <img className={styles.symbol} src={symbol} alt="" width="720" height="466" />
      <img className={styles.logo} src={logo} alt="" width="4537" height="466" />
    </div></div>
    <div className={styles.inner}>
      <PageHeader title={'작가님의 이야기를\n브랜드로.'} centered />
      <p className={styles.description}>작업 이야기를 들려주세요.<br />브랜드와 첫 상품 소개로 정리해 드려요.</p>
      <LinkButton to="/questions/about" variant="primary" className={styles.start}>작가님 이야기 시작하기</LinkButton>
      <p className={styles.notice}>DEPTH 화면 미리보기 · 문답 입력과 저장은 준비 중이에요.</p>
      <LinkButton to="/home" variant="quiet" size="small">관리 화면 미리보기</LinkButton>
    </div>
  </div>
}
