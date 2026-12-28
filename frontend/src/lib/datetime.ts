/**
 * Calendar-date helpers. Dates are ISO strings ("2027-03-15") and are handled
 * as plain calendar dates, never as instants, so nothing shifts across time
 * zones.
 */

const DAY_MS = 24 * 60 * 60 * 1000

function toUtc(isoDate: string): number {
  const [year, month, day] = isoDate.split('-').map(Number)
  return Date.UTC(year, month - 1, day)
}

function fromUtc(utc: number): string {
  return new Date(utc).toISOString().slice(0, 10)
}

export function isIsoDate(value: string | null | undefined): value is string {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value) && !Number.isNaN(toUtc(value))
}

export function addDays(isoDate: string, days: number): string {
  return fromUtc(toUtc(isoDate) + days * DAY_MS)
}

/** ISO weekday: 1 = Monday ... 7 = Sunday. */
export function isoWeekday(isoDate: string): number {
  const day = new Date(toUtc(isoDate)).getUTCDay()
  return day === 0 ? 7 : day
}

/** The Monday of the week containing the date. */
export function startOfWeek(isoDate: string): string {
  return addDays(isoDate, 1 - isoWeekday(isoDate))
}

/** The seven dates of the week containing the date, Monday first. */
export function weekDates(isoDate: string): string[] {
  const monday = startOfWeek(isoDate)
  return Array.from({ length: 7 }, (_, index) => addDays(monday, index))
}

export const WEEKDAY_NAMES = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']
export const WEEKDAY_SHORT = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']

const LONG_DATE = new Intl.DateTimeFormat('en-IN', {
  weekday: 'long',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  timeZone: 'UTC',
})
const MONTH_YEAR = new Intl.DateTimeFormat('en-IN', { month: 'long', year: 'numeric', timeZone: 'UTC' })

/** "Monday, 15 March 2027" */
export function formatLongDate(isoDate: string): string {
  return LONG_DATE.format(new Date(toUtc(isoDate)))
}

/** "March 2027" */
export function formatMonthYear(isoDate: string): string {
  return MONTH_YEAR.format(new Date(toUtc(isoDate)))
}

export function dayOfMonth(isoDate: string): number {
  return Number(isoDate.slice(8, 10))
}

/** "09:15:00" or "09:15" -> "9:15 AM" */
export function formatTime(time: string): string {
  const [hourText, minute] = time.split(':')
  const hour = Number(hourText)
  const suffix = hour < 12 ? 'AM' : 'PM'
  const hour12 = hour % 12 === 0 ? 12 : hour % 12
  return `${hour12}:${minute} ${suffix}`
}

/** "09:15:00" -> "09:15", the value an <input type="time"> uses. */
export function toTimeInputValue(time: string): string {
  return time.slice(0, 5)
}

const CLOCK_TIME = new Intl.DateTimeFormat('en-IN', { hour: 'numeric', minute: '2-digit', hour12: true })

/** The local clock time of an ISO instant, e.g. "10:42 am". */
export function formatInstantTime(isoInstant: string): string {
  return CLOCK_TIME.format(new Date(isoInstant))
}
