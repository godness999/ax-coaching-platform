import { createContext, useContext } from 'react'

// QuestionLayout이 만든 화면 공통 안내(다른 화면에 남은 저장 문제·진행 저장 실패 등)를 각 문답 화면의 본문 맨 위에 보여 주기 위한 통로.
// 안내 판단은 QuestionLayout이 하고, 배치만 QuestionSurface가 맡는다.
export const QuestionShellContext = createContext(null)
export const useQuestionShell = () => useContext(QuestionShellContext)
