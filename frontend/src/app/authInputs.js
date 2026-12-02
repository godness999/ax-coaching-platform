// String.strip() on the server uses Character.isWhitespace, which differs from JS trim().
// eslint-disable-next-line no-control-regex
const javaWhitespace = /^[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+|[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+$/g

export function validateAuthInput(fields, signup) {
  const trimmed = fields.loginId.replace(javaWhitespace, '')
  const errors = {}
  if (!trimmed) errors.loginId = '아이디를 입력해 주세요.'
  else if (/[^A-Za-z0-9_-]/.test(trimmed)) errors.loginId = '영문, 숫자, 밑줄(_), 하이픈(-)만 사용 가능합니다.'
  else if (trimmed.length < 4) errors.loginId = '아이디를 4자 이상 입력해 주세요.'
  else if (trimmed.length > 32) errors.loginId = '아이디를 32자 이하로 입력해 주세요.'
  const points = [...fields.password]
  if (!points.length) errors.password = '비밀번호를 입력해 주세요.'
  else if (points.length < 15) errors.password = '비밀번호를 15자 이상 입력해 주세요.'
  else if (points.length > 128) errors.password = '비밀번호를 128자 이하로 입력해 주세요.'
  else if (/[\uD800-\uDFFF]/u.test(fields.password)) errors.password = '비밀번호에 사용할 수 없는 문자가 있어요.'
  if (signup) {
    if (!fields.passwordConfirmation) errors.passwordConfirmation = '비밀번호를 다시 입력해 주세요.'
    else if (fields.password !== fields.passwordConfirmation) errors.passwordConfirmation = '비밀번호가 일치하지 않아요.'
  }
  const input = { loginId: trimmed.toLowerCase(), password: fields.password }
  if (signup) input.passwordConfirmation = fields.passwordConfirmation
  return { input, errors }
}
