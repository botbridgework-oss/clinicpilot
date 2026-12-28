import { useId, useRef, useState } from 'react'

import { Button } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import { Textarea } from '@/components/ui/input'
import type { Appointment } from '@/services/appointments'

interface CancelDialogProps {
  appointment: Appointment
  isSubmitting: boolean
  onConfirm: (reason: string) => void
  onClose: () => void
}

/** Asks for confirmation and an optional reason before cancelling. */
export function CancelDialog({ appointment, isSubmitting, onConfirm, onClose }: CancelDialogProps) {
  const [reason, setReason] = useState('')
  const reasonId = useId()
  const reasonRef = useRef<HTMLTextAreaElement>(null)

  return (
    <Dialog
      title="Cancel this appointment?"
      description={
        <>
          {appointment.patient.fullName} with {appointment.doctor.fullName}. This cannot be undone; the patient would
          need a new booking.
        </>
      }
      onClose={onClose}
      dismissable={!isSubmitting}
      initialFocus={reasonRef}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={isSubmitting}>
            Keep appointment
          </Button>
          <Button variant="destructive" onClick={() => onConfirm(reason)} disabled={isSubmitting}>
            {isSubmitting ? 'Cancelling…' : 'Cancel appointment'}
          </Button>
        </>
      }
    >
      <label htmlFor={reasonId} className="mb-1.5 block text-sm font-medium">
        Reason (optional)
      </label>
      <Textarea
        id={reasonId}
        ref={reasonRef}
        rows={3}
        maxLength={500}
        value={reason}
        onChange={(event) => setReason(event.target.value)}
      />
    </Dialog>
  )
}
