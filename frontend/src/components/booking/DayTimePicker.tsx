import type { UseQueryResult } from '@tanstack/react-query'

import type { ChosenTime } from '@/components/booking/FreeTimePicker'
import { Skeleton } from '@/components/ui/skeleton'
import { dayOfMonth, formatLongDate, formatTime, isoWeekday, WEEKDAY_SHORT } from '@/lib/datetime'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import type { FreeDay } from '@/services/onlineBooking'

const PARTS = [
  { label: 'Morning', from: '00:00', to: '12:00' },
  { label: 'Afternoon', from: '12:00', to: '17:00' },
  { label: 'Evening', from: '17:00', to: '24:00' },
]
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/** The days with free times side by side, and the times of the chosen day. Starts on the first day. */
export function DayTimePicker({
  days,
  value,
  onChange,
  errors = {},
}: {
  days: UseQueryResult<FreeDay[]>
  value: ChosenTime
  onChange: (value: ChosenTime) => void
  errors?: { date?: string; time?: string }
}) {
  if (days.isPending) {
    return (
      <div role="status" aria-label="Loading free times">
        <Skeleton className="h-48" />
      </div>
    )
  }
  if (days.isError) {
    return (
      <p role="alert" className="text-sm text-destructive">
        {errorMessage(days.error)}{' '}
        <button type="button" className="font-medium underline" onClick={() => void days.refetch()}>
          Try again
        </button>
      </p>
    )
  }
  if (days.data.length === 0) {
    return <p className="text-muted-foreground">This doctor has no free times online. Please call the clinic.</p>
  }
  const shown = days.data.find((day) => day.date === value.date) ?? days.data[0]
  return (
    <div>
      <div role="group" aria-label="Day" className="-mx-1 flex gap-2 overflow-x-auto px-1 pb-3 pt-1">
        {days.data.map(({ date }) => (
          <button
            key={date}
            type="button"
            aria-label={formatLongDate(date)}
            aria-pressed={date === shown.date}
            onClick={() => onChange({ date, time: '' })}
            className={cn(
              'flex min-w-18 shrink-0 flex-col items-center rounded-lg border px-3 py-2.5 transition-colors',
              date === shown.date ? 'border-primary bg-primary text-white' : 'border-border bg-card hover:border-primary',
            )}
          >
            <span className="font-semibold">{WEEKDAY_SHORT[isoWeekday(date) - 1]}</span>
            <span className={cn('text-sm', date !== shown.date && 'text-muted-foreground')}>
              {dayOfMonth(date)} {MONTHS[Number(date.slice(5, 7)) - 1]}
            </span>
          </button>
        ))}
      </div>
      <p className="mt-2 font-medium">{formatLongDate(shown.date)}</p>
      {PARTS.map(({ label, from, to }) => {
        const times = shown.times.filter((time) => time >= from && time < to)
        if (times.length === 0) return null
        return (
          <div key={label} className="mt-4">
            <p className="mb-2 text-sm text-muted-foreground">{label}</p>
            <div role="group" aria-label={label} className="grid grid-cols-3 gap-2 sm:grid-cols-5">
              {times.map((time) => {
                const picked = shown.date === value.date && time === value.time
                return (
                  <button
                    key={time}
                    type="button"
                    aria-pressed={picked}
                    onClick={() => onChange({ date: shown.date, time })}
                    className={cn(
                      'h-11 rounded-md border text-sm font-medium tabular-nums transition-colors',
                      picked ? 'border-primary bg-primary text-white' : 'border-input bg-card hover:border-primary',
                    )}
                  >
                    {formatTime(time)}
                  </button>
                )
              })}
            </div>
          </div>
        )
      })}
      {(errors.date || errors.time) && (
        <p role="alert" className="mt-2 text-sm text-destructive">
          Choose a time
        </p>
      )}
    </div>
  )
}
