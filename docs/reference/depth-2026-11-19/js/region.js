'use strict';
// An intentionally simplified tile illustration, not a cadastral boundary map.
const workshopRegions={
 A:['서울특별시','종로구 중구 용산구 성동구 광진구 동대문구 중랑구 성북구 강북구 도봉구 노원구 은평구 서대문구 마포구 양천구 강서구 구로구 금천구 영등포구 동작구 관악구 서초구 강남구 송파구 강동구'],
 B:['인천광역시','중구 동구 미추홀구 연수구 남동구 부평구 계양구 서구 강화군 옹진군'],
 C:['경기도','수원시 성남시 의정부시 안양시 부천시 광명시 평택시 동두천시 안산시 고양시 과천시 구리시 남양주시 오산시 시흥시 군포시 의왕시 하남시 용인시 파주시 이천시 안성시 김포시 화성시 광주시 양주시 포천시 여주시 연천군 가평군 양평군'],
 D:['강원특별자치도','춘천시 원주시 강릉시 동해시 태백시 속초시 삼척시 홍천군 횡성군 영월군 평창군 정선군 철원군 화천군 양구군 인제군 고성군 양양군'],
 E:['충청북도','청주시 충주시 제천시 보은군 옥천군 영동군 증평군 진천군 괴산군 음성군 단양군'],
 F:['충청남도','천안시 공주시 보령시 아산시 서산시 논산시 계룡시 당진시 금산군 부여군 서천군 청양군 홍성군 예산군 태안군'],
 G:['대전광역시','동구 중구 서구 유성구 대덕구'],H:['세종특별자치시','세종시'],
 I:['경상북도','포항시 경주시 김천시 안동시 구미시 영주시 영천시 상주시 문경시 경산시 의성군 청송군 영양군 영덕군 청도군 고령군 성주군 칠곡군 예천군 봉화군 울진군 울릉군'],
 J:['대구광역시','중구 동구 서구 남구 북구 수성구 달서구 달성군 군위군'],
 K:['전북특별자치도','전주시 군산시 익산시 정읍시 남원시 김제시 완주군 진안군 무주군 장수군 임실군 순창군 고창군 부안군'],
 L:['광주광역시','동구 서구 남구 북구 광산구'],
 M:['전라남도','목포시 여수시 순천시 나주시 광양시 담양군 곡성군 구례군 고흥군 보성군 화순군 장흥군 강진군 해남군 영암군 무안군 함평군 영광군 장성군 완도군 진도군 신안군'],
 N:['경상남도','창원시 진주시 통영시 사천시 김해시 밀양시 거제시 양산시 의령군 함안군 창녕군 고성군 남해군 하동군 산청군 함양군 거창군 합천군'],
 O:['부산광역시','중구 서구 동구 영도구 부산진구 동래구 남구 북구 해운대구 사하구 금정구 강서구 연제구 수영구 사상구 기장군'],
 P:['울산광역시','중구 남구 동구 북구 울주군'],Q:['제주특별자치도','제주시 서귀포시']
};
const workshopMapRows=[
 '          DDD       ','        DDDDDDD     ','       CDDDDDDDD    ','     CCCCDDDDDDDD   ',
 '    CCCCCCDDDDDDD   ','   BCCCCCCCDDDDD    ','   BCCACCCCDDDD     ','    CCCCCCCEDDD     ',
 '    CCCCCC EEEI     ','   FFFHFFEEEEII     ','  FFFFFGEEEEIIII    ','  FFFFFEEEEIIIII    ',
 '  FFFFFEEEIIIIIII   ','   KKKKKEEIIIIIII   ','  KKKKKKKIIJIIII    ','  KKKKKKKKIIIIIIP   ',
 '  MMMKLLKKNNIIIP    ',' MMMMMMMNNNNNOO     ',' MMMMMMNNNNNNNOOO    ',' MMMMMMNNNNNNNOO     ',
 ' MMMMMMMNNNNNNO      ','   MMMMMNNNNN        ','    MMM NN           ','                     ',
 '    QQ               ','   QQQQ              '
];
function workshopProvinceFromRegion(region){for(const [code,[province]] of Object.entries(workshopRegions))if(region.includes(province))return code;for(const [code,[,cities]] of Object.entries(workshopRegions))if(cities.split(' ').some(city=>city.length>2&&region.includes(city)))return code;return ''}
function workshopRegionBoundaries(){const edges=[];for(const [y,row] of workshopMapRows.entries())for(const [x,code] of [...row].entries()){if(!workshopRegions[code])continue;const right=row[x+1],below=workshopMapRows[y+1]?.[x];if(workshopRegions[right]&&right!==code)edges.push(`M${x*16+23} ${y*16+7}v16`);if(workshopRegions[below]&&below!==code)edges.push(`M${x*16+7} ${y*16+23}h16`)}return edges.join('')}
function workshopRegionMap(info){const active=info.provinceCode||workshopProvinceFromRegion(info.region||''),chosen=workshopRegions[active],cities=chosen?.[1].split(' ')||[],region=info.region||'';const pixels={};for(const [y,row] of workshopMapRows.entries())for(const [x,code] of [...row].entries())if(workshopRegions[code])for(let dy=0;dy<2;dy++)for(let dx=0;dx<2;dx++)(pixels[code]||=[]).push(`<rect x="${x*16+8+dx*8}" y="${y*16+8+dy*8}" width="6" height="6" rx=".5"/>`);return `<div class="question-region"><div class="question-region-layout"><svg class="question-region-map" viewBox="0 0 352 432" role="group" aria-label="지역을 선택하는 한국 지도">${Object.entries(workshopRegions).map(([code,[name]])=>`<g class="question-region-province" role="button" tabindex="0" aria-label="${name} 선택" aria-pressed="${active===code}" data-action="workshop-province" data-arg="${code}">${(pixels[code]||[]).join('')}</g>`).join('')}<path class="question-region-boundaries" d="${workshopRegionBoundaries()}" aria-hidden="true"/></svg><div class="question-region-detail"><strong>${chosen?chosen[0]:'지역을 선택해 주세요'}</strong>${chosen?`<div class="question-region-cities" role="group" aria-label="${chosen[0]} 세부 지역">${cities.map(city=>`<button type="button" class="question-region-city" aria-pressed="${region.includes(city)}" data-action="workshop-city" data-arg="${active}|${city}">${city}</button>`).join('')}</div>`:'<p class="question-hint">지도에서 광역 지역을 먼저 골라주세요.</p>'}<p class="question-region-result" aria-live="polite">${region?`선택한 곳 · ${esc(region)}`:'지역은 선택 사항이에요.'}</p></div></div><details class="question-region-manual"><summary>목록에 없거나 더 자세히 적기</summary>${field('작업하는 곳','preinfo.region','text','',{placeholder:'예: 경기도 안성시의 작은 공방'})}</details></div>`}
