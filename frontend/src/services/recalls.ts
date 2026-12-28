import { request } from '@/services/http'

/** Where a patient stands on their follow-up. Worked out by the server on every read. */
export type FollowUpStatus = 'NO_FOLLOW_UP' | 'OVERDUE' | 'DUE_TODAY' | 'UPCOMING' | 'SNOOZED' | 'BOOKED' | 'COMPLETED'

export type ReminderStatus = 'PENDING' | 'SENDING' | 'SENT' | 'DELIVERED' | 'READ' | 'FAILED' | 'CANCELLED'

/** The category pills. ALL applies no category. */
export type RecallCategory = 'ALL' | 'WITH_FOLLOW_UP' | 'DO_NOT_CONTACT' | FollowUpStatus

export const STATUS_LABELS: Record<FollowUpStatus, string> = {
  NO_FOLLOW_UP: 'No follow-up date',
  OVERDUE: 'Overdue',
  DUE_TODAY: 'Due today',
  UPCOMING: 'Future',
  SNOOZED: 'Snoozed',
  BOOKED: 'Booked',
  COMPLETED: 'Completed',
}

export const CATEGORIES: { value: RecallCategory; label: string }[] = [
  { value: 'ALL', label: 'All patients' },
  { value: 'WITH_FOLLOW_UP', label: 'With follow-up' },
  { value: 'NO_FOLLOW_UP', label: 'No follow-up date' },
  { value: 'OVERDUE', label: 'Overdue' },
  { value: 'DUE_TODAY', label: 'Due today' },
  { value: 'UPCOMING', label: 'Future' },
  { value: 'SNOOZED', label: 'Snoozed' },
  { value: 'BOOKED', label: 'Booked' },
  { value: 'COMPLETED', label: 'Completed' },
  { value: 'DO_NOT_CONTACT', label: 'Do not contact' },
]

export type RecallSort = 'patient' | 'doctor' | 'lastVisit' | 'followUpDate' | 'daysOverdue' | 'status'
export type SortDirection = 'asc' | 'desc'

/** The five figures above the table. They follow the date range, doctor and search, not the category. */
export interface RecallSummary {
  withFollowUp: number
  withoutFollowUpDate: number
  overdue: number
  futureFollowUps: number
  doNotContact: number
}

export interface RecallRow {
  patientId: string
  patientName: string
  patientCode: string
  phone: string
  doctorId: string
  doctorName: string
  lastVisit: string
  recallId: string | null
  /** The visit that asked for the follow-up; null without one. */
  appointmentId: string | null
  followUpDate: string | null
  instructions: string | null
  reminderDaysBefore: number | null
  /** Days since the follow-up date for an overdue patient, otherwise 0. */
  daysOverdue: number
  status: FollowUpStatus
  /** True when the patient has not agreed to WhatsApp messages. */
  doNotContact: boolean
  /** The state of the recall's WhatsApp reminder in the message history; null if none was queued. */
  reminderStatus: ReminderStatus | null
  /** When that reminder is, or was, due to go out. */
  reminderScheduledAt: string | null
  reminderSentAt: string | null
  /** Set while staff have put the recall aside. */
  snoozedUntil: string | null
  /** True when staff marked it completed, rather than the patient coming back. */
  closedByStaff: boolean
  lastContactAt: string | null
  lastContactOutcome: ContactOutcome | null
  contactCount: number
}

export type ContactChannel = 'PHONE' | 'WHATSAPP' | 'SMS' | 'IN_PERSON'
export type ContactOutcome = 'WILL_COME' | 'CALL_BACK' | 'NO_ANSWER' | 'DECLINED' | 'WRONG_NUMBER'

export const CONTACT_CHANNELS: { value: ContactChannel; label: string }[] = [
  { value: 'PHONE', label: 'Phone call' },
  { value: 'WHATSAPP', label: 'WhatsApp' },
  { value: 'SMS', label: 'SMS' },
  { value: 'IN_PERSON', label: 'In person' },
]

export const CONTACT_OUTCOMES: { value: ContactOutcome; label: string }[] = [
  { value: 'WILL_COME', label: 'Will come' },
  { value: 'CALL_BACK', label: 'Asked to call back' },
  { value: 'NO_ANSWER', label: 'No answer' },
  { value: 'DECLINED', label: 'Does not want to come' },
  { value: 'WRONG_NUMBER', label: 'Wrong number' },
]

export function outcomeLabel(outcome: ContactOutcome): string {
  return CONTACT_OUTCOMES.find((option) => option.value === outcome)?.label ?? outcome
}

export const MAX_SNOOZE_DAYS = 180

export interface RecallContact {
  id: string
  channel: ContactChannel
  outcome: ContactOutcome
  note: string | null
  contactedBy: string
  contactedAt: string
}

const recallPath = (recallId: string) => `/api/v1/recalls/${encodeURIComponent(recallId)}`

/** The patient's contact history, newest first. */
export function listContacts(recallId: string, signal?: AbortSignal): Promise<RecallContact[]> {
  return request<RecallContact[]>(`${recallPath(recallId)}/contacts`, { signal })
}

export function recordContact(
  recallId: string,
  contact: { channel: ContactChannel; outcome: ContactOutcome; note: string | null },
): Promise<unknown> {
  return request(`${recallPath(recallId)}/contacts`, { method: 'POST', body: contact })
}

export function snoozeRecall(recallId: string, until: string): Promise<unknown> {
  return request(`${recallPath(recallId)}/snooze`, { method: 'POST', body: { until } })
}

export function completeRecall(recallId: string, note: string | null): Promise<unknown> {
  return request(`${recallPath(recallId)}/complete`, { method: 'POST', body: { note } })
}

/** Undoes a snooze or a completion marked by hand. */
export function reopenRecall(recallId: string): Promise<unknown> {
  return request(`${recallPath(recallId)}/reopen`, { method: 'POST' })
}

export interface RecallDashboard {
  summary: RecallSummary
  items: RecallRow[]
  /** Zero-based. */
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface RecallDashboardParams {
  /** ISO dates, or empty strings for no limit. Applied to the follow-up date. */
  from: string
  to: string
  doctorId: string
  query: string
  category: RecallCategory
  /** Empty for any status. */
  status: FollowUpStatus | ''
  /** Empty for no minimum. */
  minDaysOverdue: string
  sort: RecallSort
  direction: SortDirection
  page: number
  size: number
}

export function getRecallDashboard(params: RecallDashboardParams, signal?: AbortSignal): Promise<RecallDashboard> {
  const search = new URLSearchParams({
    sort: params.sort,
    direction: params.direction,
    page: String(params.page),
    size: String(params.size),
  })
  if (params.from) search.set('from', params.from)
  if (params.to) search.set('to', params.to)
  if (params.doctorId) search.set('doctorId', params.doctorId)
  if (params.query.trim()) search.set('q', params.query.trim())
  if (params.category !== 'ALL') search.set('category', params.category)
  if (params.status) search.set('status', params.status)
  if (params.minDaysOverdue.trim()) search.set('minDaysOverdue', params.minDaysOverdue.trim())
  return request<RecallDashboard>(`/api/v1/recalls?${search.toString()}`, { signal })
}
