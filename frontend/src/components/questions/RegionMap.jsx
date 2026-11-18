import { provinceFromRegion, workshopMapRows, workshopRegions } from '../../app/regionMap'
import FormField from '../common/FormField'
import styles from './RegionMap.module.css'

const pixels = {}
const edges = []
workshopMapRows.forEach((row, y) => [...row].forEach((code, x) => {
  if (!workshopRegions[code]) return
  for (let dy = 0; dy < 2; dy++) for (let dx = 0; dx < 2; dx++) (pixels[code] ||= []).push([x * 16 + 8 + dx * 8, y * 16 + 8 + dy * 8])
  const right = row[x + 1]
  const below = workshopMapRows[y + 1]?.[x]
  if (workshopRegions[right] && right !== code) edges.push(`M${x * 16 + 23} ${y * 16 + 7}v16`)
  if (workshopRegions[below] && below !== code) edges.push(`M${x * 16 + 7} ${y * 16 + 23}h16`)
}))
const boundaries = edges.join('')

// 단순화한 지역 타일 지도. 광역 지역을 고른 뒤 세부 지역을 고르거나 직접 적는다.
export default function RegionMap({ region, provinceCode, onChange }) {
  const active = provinceCode || provinceFromRegion(region)
  const chosen = workshopRegions[active]
  const cities = chosen ? chosen[1].split(' ') : []
  const pickProvince = (code) => onChange({ provinceCode: code, region: '' })

  return <div className={styles.region}>
    <div className={styles.layout}>
      <svg className={styles.map} viewBox="0 0 352 432" role="group" aria-label="지역을 선택하는 한국 지도">
        {Object.entries(workshopRegions).map(([code, [name]]) => <g key={code} className={styles.province} role="button" tabIndex={0} aria-label={name + ' 선택'} aria-pressed={active === code}
          onClick={() => pickProvince(code)} onKeyDown={(event) => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); pickProvince(code) } }}>
          {(pixels[code] || []).map(([x, y]) => <rect key={x + '-' + y} x={x} y={y} width="6" height="6" rx=".5" />)}
        </g>)}
        <path className={styles.boundaries} d={boundaries} aria-hidden="true" />
      </svg>
      <div className={styles.detail}>
        <strong>{chosen ? chosen[0] : '지역을 선택해 주세요'}</strong>
        {chosen
          ? <div className={styles.cities} role="group" aria-label={chosen[0] + ' 세부 지역'}>
            {cities.map((city) => <button key={city} type="button" className={styles.city} aria-pressed={region === chosen[0] + ' ' + city}
              onClick={() => onChange({ provinceCode: active, region: chosen[0] + ' ' + city })}>{city}</button>)}
          </div>
          : <p className={styles.hint}>지도에서 광역 지역을 먼저 골라주세요. 목록 아래에서 직접 적을 수도 있어요.</p>}
        <p className={styles.result} aria-live="polite">{region ? '선택한 곳 · ' + region : '지역은 선택 사항이에요.'}</p>
      </div>
    </div>
    <details className={styles.manual}>
      <summary>목록에 없거나 더 자세히 적기</summary>
      <FormField label="작업하는 곳" placeholder="예: 경기도 안성시의 작은 공방" value={region} onChange={(event) => onChange({ provinceCode: provinceFromRegion(event.target.value), region: event.target.value })} />
    </details>
  </div>
}
