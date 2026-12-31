import { request } from '@/services/http'

const BASE = '/api/v1/public/password-reset'

/** The answer is the same whether or not the number has a login. */
export function requestPasswordReset(phone: string): Promise<{ resetId: string }> {
  return request(BASE, { method: 'POST', body: { phone }, anonymous: true })
}

export function completePasswordReset(resetId: string, code: string, password: string): Promise<void> {
  return request(`${BASE}/${encodeURIComponent(resetId)}`, { method: 'POST', body: { code, password }, anonymous: true })
}
