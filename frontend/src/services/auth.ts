import { request } from '@/services/http'

export type Role = 'DOCTOR' | 'RECEPTIONIST'

export interface UserInfo {
  id: string
  fullName: string
  role: Role
  owner: boolean
  clinicId: string
  clinicName: string
}

export interface Session {
  accessToken: string
  /** Epoch milliseconds after which the token is no longer valid. */
  expiresAt: number
  user: UserInfo
}

export interface LoginResponse {
  accessToken: string
  tokenType: string
  expiresInSeconds: number
  user: UserInfo
}

const STORAGE_KEY = 'clinicpilot.session'

export async function login(phone: string, password: string): Promise<Session> {
  const response = await request<LoginResponse>('/api/v1/auth/login', {
    method: 'POST',
    body: { phone, password },
    anonymous: true,
  })
  return toSession(response)
}

export function toSession(response: LoginResponse): Session {
  return {
    accessToken: response.accessToken,
    expiresAt: Date.now() + response.expiresInSeconds * 1000,
    user: response.user,
  }
}

/**
 * The session is kept in sessionStorage: it survives a page reload but ends
 * when the tab closes. This is interim, until refresh tokens in an HttpOnly
 * cookie are implemented and the access token can live in memory only.
 */
export function loadSession(): Session | null {
  try {
    const raw = window.sessionStorage.getItem(STORAGE_KEY)
    if (!raw) return null
    const session = JSON.parse(raw) as Session
    if (!session.accessToken || session.expiresAt <= Date.now()) {
      clearSession()
      return null
    }
    return session
  } catch {
    clearSession()
    return null
  }
}

export function saveSession(session: Session) {
  window.sessionStorage.setItem(STORAGE_KEY, JSON.stringify(session))
}

export function clearSession() {
  window.sessionStorage.removeItem(STORAGE_KEY)
}
