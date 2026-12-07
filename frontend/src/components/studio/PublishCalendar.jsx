import { useState } from 'react'
import { seoulToday } from '../../app/studioModel'
import { cx } from './cx'
import s from './PublishCalendar.module.css'

const weekdays = ['일', '월', '화', '수', '목', '금', '토']

const dateLabel = (date) => {
  const [year, month, day] = date.split('-').map(Number)
  return `${year}년 ${month}월 ${day}일`
}

// 첨부본 studioCalendar. 달 이동은 화면 상태만 바꾸고 저장하지 않는다. 일정 기록 기능이 아직 없어 날짜 칸은 비어 있다.
export default function PublishCalendar({ small = false, className }) {
  const today = seoulToday()
  const [month, setMonth] = useState(today.slice(0, 7))
  const [selected, setSelected] = useState(today)
  const [year, mm] = month.split('-').map(Number)
  const days = new Date(year, mm, 0).getDate()
  const offset = new Date(year, mm - 1, 1).getDay()
  const move = (delta) => {
    const date = new Date(year, mm - 1 + delta, 1)
    const nextMonth = date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0')
    setMonth(nextMonth)
    setSelected(nextMonth === today.slice(0, 7) ? today : nextMonth + '-01')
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
        const classes = cx(s.day, isToday && s.today)
        return small
          ? <div key={day} className={classes} aria-hidden="true"><span>{i + 1}</span></div>
          : <button key={day} type="button" className={classes} onClick={() => setSelected(day)}
            aria-label={dateLabel(day)} aria-current={isToday ? 'date' : undefined}
            aria-pressed={selected === day}><span>{i + 1}</span></button>
      })}
    </div>
    {small ? <p className={s.srOnly}>오늘 {dateLabel(today)} · 발행 일정 미연동</p> : <div className={s.selection} role="status">
      <strong>{dateLabel(selected)}</strong><span>발행 일정은 아직 연결되지 않았어요.</span>
    </div>}
  </div>
}
