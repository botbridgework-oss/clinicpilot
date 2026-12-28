import type { Role } from '@/services/auth'
import { request } from '@/services/http'

/** A person who can sign in to this clinic. Never carries a password. */
export interface StaffMember {
  id: string
  fullName: string
  /** E.164; this is what they sign in with. */
  phone: string
  role: Role
  owner: boolean
  /** False once deactivated: the person can no longer sign in. */
  active: boolean
  qualification: string | null
  specialization: string | null
  registrationNo: string | null
  lastLoginAt: string | null
}

export interface NewStaffInput {
  fullName: string
  phone: string
  role: Role
  password: string
  qualification: string | null
  specialization: string | null
  registrationNo: string | null
}

export const MIN_PASSWORD_LENGTH = 8
export const MAX_PASSWORD_LENGTH = 72

export function listStaff(signal?: AbortSignal): Promise<StaffMember[]> {
  return request<StaffMember[]>('/api/v1/staff', { signal })
}

export function createStaff(input: NewStaffInput): Promise<StaffMember> {
  return request<StaffMember>('/api/v1/staff', { method: 'POST', body: input })
}

export function setStaffActive(id: string, active: boolean): Promise<StaffMember> {
  return request<StaffMember>(`/api/v1/staff/${encodeURIComponent(id)}/active`, { method: 'PUT', body: { active } })
}

export function resetStaffPassword(id: string, password: string): Promise<StaffMember> {
  return request<StaffMember>(`/api/v1/staff/${encodeURIComponent(id)}/password`, {
    method: 'PUT',
    body: { password },
  })
}
