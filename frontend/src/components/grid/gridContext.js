import { createContext, useContext } from 'react'

// GridScreen이 알려주는 그리드 종류와 현재 축소 배율. 슬롯 배치·입력 칸 맞춤이 읽는다.
export const GridContext = createContext({ variant: 'question', scale: 1 })
export const useGrid = () => useContext(GridContext)
