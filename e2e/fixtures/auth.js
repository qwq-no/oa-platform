/** 登录与本地会话注入，供所有 spec 复用。 */
export const WEB = 'http://localhost:5173'
export const API = 'http://localhost:8080/api'

export async function login(request) {
  const r = await request.post(`${API}/auth/login`, {
    data: { username: 'EMP0001', password: '123456' },
  })
  const b = await r.json()
  if (!b?.data?.accessToken) throw new Error('登录失败: ' + JSON.stringify(b))
  return b.data
}

/** 在首个导航前把 token/user 写进 localStorage。 */
export async function authState(page, auth) {
  await page.addInitScript(({ token, user }) => {
    localStorage.setItem('accessToken', token)
    localStorage.setItem('user', JSON.stringify(user))
  }, { token: auth.accessToken, user: auth.user || {} })
}
