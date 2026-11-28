// String.strip() on the server uses Character.isWhitespace, which differs from JS trim().
// eslint-disable-next-line no-control-regex
const javaWhitespace = /^[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+|[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+$/g

export function validateAuthInput(fields, signup) {
  const trimmed = fields.loginId.replace(javaWhitespace, '')
  const errors = {}
  if (!/^[A-Za-z0-9_-]{4,32}$/.test(trimmed)) errors.loginId = '영문, 숫자, 밑줄, 하이픈으로 4~32자를 입력해 주세요.'
  const points = [...fields.password]
  if (points.length < 15 || points.length > 128 || /[\uD800-\uDFFF]/u.test(fields.password)) {
    errors.password = '비밀번호를 15~128자로 입력해 주세요.'
  }
  if (signup && fields.password !== fields.passwordConfirmation) errors.passwordConfirmation = '비밀번호가 일치하지 않아요.'
  const input = { loginId: trimmed.toLowerCase(), password: fields.password }
  if (signup) input.passwordConfirmation = fields.passwordConfirmation
  return { input, errors }
}
