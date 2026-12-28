import type { UseQueryResult } from '@tanstack/react-query'

import { Field } from '@/components/ui/field'
import { Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { formatLongDate, formatTime } from '@/lib/datetime'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import type { FreeDay } from '@/services/onlineBooking'

export interface ChosenTime {
  date: string
  time: string
}

/** Choose a date that has free times, then one of its times. */
export function FreeTimePicker({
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
        <Skeleton className="h-10" />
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
    return <p className="text-sm text-muted-foreground">This doctor has no free times online. Please call the clinic.</p>
  }
  const times = days.data.find((day) => day.date === value.date)?.times ?? []
  return (
    <>
      <Field label="Date" required error={errors.date}>
        {(props) => (
          <Select {...props} value={value.date} onChange={(event) => onChange({ date: event.target.value, time: '' })}>
            <option value="">Select date</option>
            {days.data.map((day) => (
              <option key={day.date} value={day.date}>
                {formatLongDate(day.date)}
              </option>
            ))}
          </Select>
        )}
      </Field>
      {value.date && (
        <div>
          <p id="free-times-label" className="mb-1.5 text-sm font-medium">
            Time{' '}
            <span className="text-destructive" aria-hidden="true">
              *
            </span>
          </p>
          <div role="group" aria-labelledby="free-times-label" className="grid grid-cols-3 gap-2">
            {times.map((time) => (
              <button
                key={time}
                type="button"
                aria-pressed={time === value.time}
                onClick={() => onChange({ date: value.date, time })}
                className={cn(
                  'h-10 rounded-md border text-sm font-medium tabular-nums transition-colors',
                  time === value.time
                    ? 'border-primary bg-primary text-primary-foreground'
                    : 'border-input bg-card hover:bg-muted',
                )}
              >
                {formatTime(time)}
              </button>
            ))}
          </div>
          {errors.time && (
            <p role="alert" className="mt-1.5 text-sm text-destructive">
              {errors.time}
            </p>
          )}
        </div>
      )}
    </>
  )
}
