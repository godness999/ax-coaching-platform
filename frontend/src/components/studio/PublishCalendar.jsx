import { useState } from 'react'
import { seoulToday } from '../../app/studioModel'
import { cx } from './cx'
import s from './PublishCalendar.module.css'

const weekdays = ['일', '월', '화', '수', '목', '금', '토']

// 첨부본 studioCalendar. 달 이동은 화면 상태만 바꾸고 저장하지 않는다. 일정 기록 기능이 아직 없어 날짜 칸은 비어 있다.
export default function PublishCalendar({ small = false, className }) {
  const today = seoulToday()
  const [month, setMonth] = useState(today.slice(0, 7))
  const [year, mm] = month.split('-').map(Number)
  const days = new Date(year, mm, 0).getDate()
  const offset = new Date(year, mm - 1, 1).getDay()
  const move = (delta) => {
    const date = new Date(year, mm - 1 + delta, 1)
    setMonth(date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0'))
  }
  const title = year + '년 ' + mm + '월'
  return <div className={cx(s.calendar, small && s.small, className)}>
    <div className={s.title}>
      <strong aria-live="polite">{title}</strong>
      <div>
        <button type="button" className={s.nav} onClick={() => move(-1)} aria-label="이전 달">‹</button>
        <button type="button" className={s.nav} onClick={() => move(1)} aria-label="다음 달">›</button>
      </div>
    </div>
    <div className={s.grid} role="group" aria-label={title + ' 일정'}>
      {weekdays.map((d) => <span key={d} className={s.weekday} aria-hidden="true">{d}</span>)}
      {Array.from({ length: offset }, (_, i) => <div key={'blank-' + i} aria-hidden="true" />)}
      {Array.from({ length: days }, (_, i) => {
        const day = month + '-' + String(i + 1).padStart(2, '0')
        const isToday = day === today
        return <div key={day} className={cx(s.day, isToday && s.today)} aria-hidden="true"><span>{i + 1}</span></div>
      })}
      <p className={s.srOnly}>{title}에 등록된 일정이 없어요.</p>
    </div>
  </div>
}
