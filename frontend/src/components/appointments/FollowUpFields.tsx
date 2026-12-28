import { useId } from 'react'

import { Input, Select, Textarea } from '@/components/ui/input'
import { addDays } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import {
  MAX_FOLLOW_UP_INSTRUCTIONS,
  REMINDER_OPTIONS,
  type FollowUpValue,
  type ReminderDays,
} from '@/services/followUps'

interface FollowUpFieldsProps {
  value: FollowUpValue
  onChange: (value: FollowUpValue) => void
  disabled?: boolean
}

/**
 * Whether the patient should come back and, if so, when, with what
 * instructions and how long before the date to remind them. The date,
 * instructions and reminder are shown only when a follow-up is required.
 */
export function FollowUpFields({ value, onChange, disabled }: FollowUpFieldsProps) {
  const requiredId = useId()
  const dateId = useId()
  const instructionsId = useId()
  const reminderId = useId()
  const reminderHintId = useId()
  const today = todayIsoDate()

  return (
    <div className="grid gap-4">
      <fieldset disabled={disabled}>
        <legend className="mb-1.5 block text-sm font-medium">Follow-up required</legend>
        <div className="flex h-10 items-center gap-6">
          {[
            { label: 'Yes', required: true },
            { label: 'No', required: false },
          ].map((option) => (
            <label key={option.label} className="inline-flex items-center gap-2 text-sm">
              <input
                type="radio"
                name={requiredId}
                className="size-4 accent-primary"
                checked={value.required === option.required}
                onChange={() => onChange({ ...value, required: option.required })}
              />
              {option.label}
            </label>
          ))}
        </div>
      </fieldset>

      {value.required && (
        <>
          <div>
            <label htmlFor={dateId} className="mb-1.5 block text-sm font-medium">
              Follow-up date
            </label>
            <Input
              id={dateId}
              type="date"
              disabled={disabled}
              min={addDays(today, 1)}
              max={addDays(today, 365)}
              value={value.date}
              onChange={(event) => onChange({ ...value, date: event.target.value })}
            />
          </div>
          <div>
            <label htmlFor={instructionsId} className="mb-1.5 block text-sm font-medium">
              Follow-up instructions <span className="font-normal text-muted-foreground">(optional)</span>
            </label>
            <Textarea
              id={instructionsId}
              rows={2}
              disabled={disabled}
              maxLength={MAX_FOLLOW_UP_INSTRUCTIONS}
              value={value.instructions}
              onChange={(event) => onChange({ ...value, instructions: event.target.value })}
            />
          </div>
          <div>
            <label htmlFor={reminderId} className="mb-1.5 block text-sm font-medium">
              Remind the patient
            </label>
            <Select
              id={reminderId}
              disabled={disabled}
              aria-describedby={reminderHintId}
              value={String(value.reminderDays)}
              onChange={(event) => onChange({ ...value, reminderDays: Number(event.target.value) as ReminderDays })}
            >
              {REMINDER_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </Select>
            <p id={reminderHintId} className="mt-1.5 text-sm text-muted-foreground">
              A patient who has agreed to WhatsApp messages gets one reminder then, unless they have already booked
              or come back.
            </p>
          </div>
        </>
      )}
    </div>
  )
}
