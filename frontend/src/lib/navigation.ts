import {
  BarChart3,
  Building2,
  CalendarClock,
  CalendarDays,
  Clock,
  LayoutDashboard,
  ListOrdered,
  MessageSquare,
  UserCog,
  Users,
  type LucideIcon,
} from 'lucide-react'

import type { UserInfo } from '@/services/auth'

export interface NavItem {
  to: string
  label: string
  icon: LucideIcon
  /** Match the path exactly (the dashboard at "/"), not as a prefix. */
  exact?: boolean
}

export interface NavGroup {
  /** Null for the main group, which has no heading. */
  heading: string | null
  items: NavItem[]
}

const DASHBOARD: NavItem = { to: '/', label: 'Dashboard', icon: LayoutDashboard, exact: true }
const QUEUE: NavItem = { to: '/queue', label: 'Queue', icon: ListOrdered }
const APPOINTMENTS: NavItem = { to: '/appointments', label: 'Appointments', icon: CalendarDays }
const PATIENTS: NavItem = { to: '/patients', label: 'Patients', icon: Users }
const PATIENT_RECALL: NavItem = { to: '/recalls', label: 'Patient Recall', icon: CalendarClock }
const MESSAGES: NavItem = { to: '/messages', label: 'Messages', icon: MessageSquare }
const REPORTS: NavItem = { to: '/reports', label: 'Reports', icon: BarChart3 }
const CLINIC_PROFILE: NavItem = { to: '/settings/clinic', label: 'Clinic profile', icon: Building2 }
const WORKING_HOURS: NavItem = { to: '/settings/hours', label: 'Working hours', icon: Clock }
const STAFF: NavItem = { to: '/settings/staff', label: 'Staff', icon: UserCog }

type Role = UserInfo['role']

/**
 * The menu for a role.
 *
 * - Everyone runs the day: dashboard, queue, appointments, patients,
 *   patient recall, messages and reports (the reports page itself hides revenue from
 *   everyone but the owner).
 * - Doctors also get Settings: the clinic profile (theirs to read, the
 *   owner's to edit, plus their own credentials) and working hours.
 * - The clinic owner also gets Staff: who can sign in to this clinic.
 * - Receptionists have no Settings.
 *
 * The server enforces the same rules; the menu only avoids offering pages
 * that would refuse the user.
 */
export function navigationFor(user: Pick<UserInfo, 'role'> & { owner?: boolean }): NavGroup[] {
  const main: NavGroup = {
    heading: null,
    items: [DASHBOARD, QUEUE, APPOINTMENTS, PATIENTS, PATIENT_RECALL, MESSAGES, REPORTS],
  }
  if (user.role === 'DOCTOR') {
    const settings = user.owner ? [CLINIC_PROFILE, WORKING_HOURS, STAFF] : [CLINIC_PROFILE, WORKING_HOURS]
    return [main, { heading: 'Settings', items: settings }]
  }
  return [main]
}

/** Paths under /settings are for doctors only, and staff management for the clinic owner only. */
export function canOpen(path: string, role: Role, owner = false): boolean {
  if (path.startsWith('/settings/staff')) return role === 'DOCTOR' && owner
  return !path.startsWith('/settings') || role === 'DOCTOR'
}

export const ROLE_LABELS: Record<Role, string> = { DOCTOR: 'Doctor', RECEPTIONIST: 'Receptionist' }

/** How the signed-in person is described under their name. */
export function roleLabel(user: Pick<UserInfo, 'role' | 'owner'>): string {
  return user.role === 'DOCTOR' && user.owner ? 'Doctor · Clinic owner' : ROLE_LABELS[user.role]
}

/** "Dr. Anita Deshmukh" -> "AD"; used in the avatar. */
export function initials(fullName: string): string {
  const words = fullName
    .replace(/^dr\.?\s+/i, '')
    .trim()
    .split(/\s+/)
    .filter(Boolean)
  if (words.length === 0) return '?'
  const first = words[0][0]
  const last = words.length > 1 ? words[words.length - 1][0] : ''
  return (first + last).toUpperCase()
}
