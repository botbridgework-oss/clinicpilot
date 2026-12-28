import { useRef, useState } from 'react'

import { FollowUpFields } from '@/components/appointments/FollowUpFields'
import { Button } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import type { Appointment } from '@/services/appointments'
import { followUpProblem, NO_FOLLOW_UP, type FollowUpValue } from '@/services/followUps'

interface CompleteDialogProps {
  appointment: Appointment
  isSubmitting: boolean
  /** Receives the follow-up as entered; `required` is false when the patient need not come back. */
  onConfirm: (followUp: FollowUpValue) => void
  onClose: () => void
}

/** Confirms the end of a visit and records whether, and when, the patient should come back. */
export function CompleteDialog({ appointment, isSubmitting, onConfirm, onClose }: CompleteDialogProps) {
  const [followUp, setFollowUp] = useState<FollowUpValue>(NO_FOLLOW_UP)
  const [problem, setProblem] = useState<string | null>(null)
  const confirmRef = useRef<HTMLButtonElement>(null)

  const confirm = () => {
    const found = followUpProblem(followUp)
    setProblem(found)
    if (!found) onConfirm(followUp)
  }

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
          <Button ref={confirmRef} onClick={confirm} disabled={isSubmitting}>
            {isSubmitting ? 'Saving…' : 'Complete visit'}
          </Button>
        </>
      }
    >
      <FollowUpFields
        value={followUp}
        disabled={isSubmitting}
        onChange={(value) => {
          setFollowUp(value)
          setProblem(null)
        }}
      />
      {problem && (
        <p role="alert" className="mt-3 text-sm text-destructive">
          {problem}
        </p>
      )}
    </Dialog>
  )
}
