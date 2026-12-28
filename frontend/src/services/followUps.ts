import { request } from '@/services/http'

/** How many days before the follow-up the patient is reminded; 0 is the day itself. */
export type ReminderDays = 0 | 1 | 2

export const REMINDER_OPTIONS: { value: ReminderDays; label: string }[] = [
  { value: 0, label: 'On the follow-up date' },
  { value: 1, label: '1 day before' },
  { value: 2, label: '2 days before' },
]

export const DEFAULT_REMINDER_DAYS: ReminderDays = 1
export const MAX_FOLLOW_UP_INSTRUCTIONS = 500

/** The follow-up fields as they sit in a form. */
export interface FollowUpValue {
  required: boolean
  /** ISO date, or an empty string while none is chosen. */
  date: string
  instructions: string
  reminderDays: ReminderDays
}

export const NO_FOLLOW_UP: FollowUpValue = {
  required: false,
  date: '',
  instructions: '',
  reminderDays: DEFAULT_REMINDER_DAYS,
}

/** A problem that stops the follow-up being saved, or null. */
export function followUpProblem(value: FollowUpValue): string | null {
  if (value.required && value.date === '') {
    return 'Choose the follow-up date, or set "Follow-up required" to No.'
  }
  return null
}

export function reminderLabel(days: number | null): string {
  return REMINDER_OPTIONS.find((option) => option.value === days)?.label ?? ''
}

/** The follow-up of one visit, as the server holds it. */
export interface FollowUp {
  appointmentId: string
  /** False when the visit has no follow-up; the fields below are then null. */
  required: boolean
  recallId: string | null
  followUpDate: string | null
  instructions: string | null
  reminderDaysBefore: ReminderDays | null
  createdAt: string | null
  updatedAt: string | null
  /** True for a doctor once the visit is completed. */
  canEdit: boolean
}

const path = (appointmentId: string) => `/api/v1/appointments/${encodeURIComponent(appointmentId)}/follow-up`

export function getFollowUp(appointmentId: string, signal?: AbortSignal): Promise<FollowUp> {
  return request<FollowUp>(path(appointmentId), { signal })
}

/** Sets, changes or (with `required` false) withdraws the follow-up of a completed visit. */
export function saveFollowUp(appointmentId: string, value: FollowUpValue): Promise<FollowUp> {
  const body = value.required
    ? {
        required: true,
        followUpDate: value.date,
        instructions: value.instructions.trim() || null,
        reminderDaysBefore: value.reminderDays,
      }
    : { required: false }
  return request<FollowUp>(path(appointmentId), { method: 'PUT', body })
}

export function toFollowUpValue(followUp: FollowUp): FollowUpValue {
  if (!followUp.required) return NO_FOLLOW_UP
  return {
    required: true,
    date: followUp.followUpDate ?? '',
    instructions: followUp.instructions ?? '',
    reminderDays: followUp.reminderDaysBefore ?? DEFAULT_REMINDER_DAYS,
  }
}
