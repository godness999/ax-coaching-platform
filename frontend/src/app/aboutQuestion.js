import { getQuestionCheckpointPath, questionStages } from './navigation'

export const aboutStage = questionStages.find(({ id }) => id === 'about')
export const aboutCheckpointPath = getQuestionCheckpointPath(aboutStage.id)

export const aboutFields = [
  { name: 'artistName', label: '어떻게 불러드릴까요?', summaryLabel: '작가명 또는 호칭', help: '작가명이나 편한 호칭을 알려주세요.', placeholder: '작가명 또는 호칭', requiredMessage: '작가명 또는 호칭을 입력해 주세요.' },
  { name: 'workField', label: '주로 어떤 작업을 하시나요?', summaryLabel: '주로 하는 작업', help: '한 가지 분야로 딱 정하지 않으셔도 괜찮아요.', placeholder: '작업 분야', requiredMessage: '주로 하는 작업을 입력해 주세요.' },
]

export function getAboutAnswer(answers, name) {
  return typeof answers[name] === 'string' ? answers[name] : ''
}

export function getMissingAboutFields(answers) {
  return aboutFields.filter(({ name }) => !getAboutAnswer(answers, name).trim())
}
