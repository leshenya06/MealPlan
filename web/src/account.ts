export type Profile = { id: string; login: string; displayName: string; role: 'admin' | 'user' }
type Session = { profile: Profile; accessToken: string }

let session: Session | null = null
let refreshPending: Promise<Session | null> | null = null

async function request<T>(path: string, method: string, body?: object, bearer = ''): Promise<T> {
  const headers = new Headers()
  if (bearer) headers.set('Authorization', 'Bearer ' + bearer)
  if (body) headers.set('Content-Type', 'application/json')
  const response = await fetch('/api/accounts' + path, { method, headers, body: body && JSON.stringify(body) })
  if (!response.ok) {
    const data = await response.json().catch(() => null)
    if (response.status === 401) throw new SessionError(data?.title ?? 'Войдите снова.')
    if (response.status === 403) throw new Error('Вход доступен только администраторам.')
    throw new Error(data?.title ?? `Ошибка сервера (${response.status}).`)
  }
  return response.status === 204 ? undefined as T : response.json()
}

class SessionError extends Error {}

export function refreshSession() {
  if (!refreshPending) {
    refreshPending = request<Session>('/refresh', 'POST', {}).then(result => session = result).catch(error => {
      if (!(error instanceof SessionError)) throw error
      return session = null
    }).finally(() => { refreshPending = null })
  }
  return refreshPending
}

export async function authorizedFetch(path: string, init: RequestInit) {
  function send() {
    const headers = new Headers(init.headers)
    if (session) headers.set('Authorization', 'Bearer ' + session.accessToken)
    return fetch(path, { ...init, headers })
  }

  const response = await send()
  if (response.status !== 401) return response
  if (await refreshSession()) return send()
  window.dispatchEvent(new Event('mealplan-session-expired'))
  return response
}

async function currentToken() {
  if (session) {
    const payload = JSON.parse(atob(session.accessToken.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    if (payload.exp * 1000 > Date.now() + 30_000) return session.accessToken
  }
  const fresh = await refreshSession()
  if (!fresh) {
    window.dispatchEvent(new Event('mealplan-session-expired'))
    throw new Error('Сеанс завершён. Войдите снова.')
  }
  return fresh.accessToken
}

export const accountApi = {
  async login(login: string, password: string) {
    session = await request<Session>('/login', 'POST', { login, password, browser: true })
    return session.profile
  },
  async update(login: string, displayName: string, currentPassword: string, newPassword: string | null) {
    return request<Profile>('/me', 'PUT', { login, displayName, currentPassword, newPassword }, await currentToken())
  },
  async createAdministrator(login: string, displayName: string, password: string) {
    return request<Profile>('/administrators', 'POST', { login, displayName, password }, await currentToken())
  },
  async logout() {
    await request('/logout', 'POST', undefined, await currentToken())
    session = null
  },
  async delete(password: string) {
    await request('/me', 'DELETE', { password }, await currentToken())
    session = null
  }
}
