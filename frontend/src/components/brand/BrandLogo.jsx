import { Link } from 'react-router-dom'
import logo from '../../assets/brand/depth-logo.svg'
import styles from './BrandLogo.module.css'

const logoLabels = { '/home': 'DEPTH 홈', '/work': 'DEPTH 제작' }

// 플랫폼(DEPTH) 로고 링크. 사용자의 브랜드 로고·결과물 이미지가 아니다.
// tone: 생략하면 온보딩·MAIN 테마 안에서만 흰색으로 바꾼다. 'light'는 항상 흰색, 'dark'는 테마와 관계없이 원본(검정)을 유지한다(밝은 문서 표면 등).
// inverse: 기존 호출부 호환용. true면 tone="light"와 같다.
export default function BrandLogo({ to = '/', inverse = false, tone, onClick }) {
  const resolved = inverse ? 'light' : tone
  return <Link to={to} aria-label={logoLabels[to] || 'DEPTH 소개'} onClick={onClick} className={styles.link}>
    <img src={logo} alt="" width="4537" height="466" data-tone={resolved} />
  </Link>
}
