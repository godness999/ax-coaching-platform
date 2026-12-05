// 첨부본 views.js navIcon·workshop.js 공방 아이콘·task-design.js designIcon의 선 아이콘. 모두 장식용(aria-hidden)이다.
const navPaths = {
  home: <path d="M4 11.5 12 4l8 7.5M6 10v10h12V10M10 20v-5h4v5" />,
  create: <><rect x="3" y="3" width="7" height="7" rx="1" /><rect x="14" y="3" width="7" height="7" rx="1" /><rect x="3" y="14" width="7" height="7" rx="1" /><rect x="14" y="14" width="7" height="7" rx="1" /></>,
  publish: <><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M7 3v4m10-4v4M3 10h18m-14 4h3m-3 3h3" /></>,
  sales: <><path d="M3 20h18M5 16l5-5 4 3 5-7" /><path d="M16 7h3v3" /></>,
  opportunity: <><circle cx="12" cy="12" r="9" /><path d="m15.5 8.5-2 5-5 2 2-5z" /></>,
  workshop: <><circle cx="12" cy="8" r="3" /><path d="M5 21v-2a7 7 0 0 1 14 0v2" /></>,
  notifications: <><path d="M6 17V11a6 6 0 0 1 12 0v6l1.5 2h-15z" /><path d="M10 21h4" /></>,
  settings: <><circle cx="12" cy="12" r="3" /><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" /></>,
  help: <><circle cx="12" cy="12" r="9" /><path d="M9.6 9a2.5 2.5 0 0 1 4.85 1c0 1.75-2.45 2.5-2.45 4" /><path d="M12 17h.01" /></>,
}

export function NavIcon({ kind, className }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{navPaths[kind]}</svg>
}

const designPaths = {
  sales: 'M5 27h25 M8 23v-7h4v7 M17 23V9h4v14 M26 23V4',
  customer: 'M5 6h24v17H17l-7 6v-6H5z M10 12h14 M10 17h9',
  photo: 'M4 9h7l3-4h7l3 4h6v20H4z M23 19a6 6 0 1 1-12 0 6 6 0 0 1 12 0',
  document: 'M8 4h9l7 7v17H8z M17 4v8h7 M12 17h8 M12 22h6',
}

export function DesignIcon({ kind, className }) {
  return <svg className={className} viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false"><path d={designPaths[kind] || designPaths.document} /></svg>
}
