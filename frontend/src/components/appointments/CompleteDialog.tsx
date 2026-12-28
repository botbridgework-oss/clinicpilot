import { useId, useRef, useState } from 'react'

import { Button } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { addDays } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import type { Appointment } from '@/services/appointments'

interface CompleteDialogProps {
  appointment: Appointment
  isSubmitting: boolean
  /** `followUpDate` is an ISO date, or an empty string for none. */
  onConfirm: (followUpDate: string) => void
  onClose: () => void
}

/** Confirms the end of a visit and optionally records when the patient should come back. */
export function CompleteDialog({ appointment, isSubmitting, onConfirm, onClose }: CompleteDialogProps) {
  const [followUpDate, setFollowUpDate] = useState('')
  const dateId = useId()
  const hintId = useId()
  const confirmRef = useRef<HTMLButtonElement>(null)
  const today = todayIsoDate()

  return (
    <Dialog
      title="Complete this visit?"
      description={
        <>
          {appointment.patient.fullName} with {appointment.doctor.fullName}.
        </>
      }
      onClose={onClose}
      dismissable={!isSubmitting}
      initialFocus={confirmRef}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={isSubmitting}>
            Not yet
          </Button>
          <Button ref={confirmRef} onClick={() => onConfirm(followUpDate)} disabled={isSubmitting}>
            {isSubmitting ? 'Saving…' : 'Complete visit'}
          </Button>
        </>
      }
    >
      <label htmlFor={dateId} className="mb-1.5 block text-sm font-medium">
        Follow-up date <span className="font-normal text-muted-foreground">(optional)</span>
      </label>
      <Input
        id={dateId}
        type="date"
        min={addDays(today, 1)}
        max={addDays(today, 365)}
        aria-describedby={hintId}
        value={followUpDate}
        onChange={(event) => setFollowUpDate(event.target.value)}
      />
      <p id={hintId} className="mt-1.5 text-sm text-muted-foreground">
        If the patient has agreed to WhatsApp messages, they get a reminder the day before.
      </p>
    </Dialog>
  )
}
