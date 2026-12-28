import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import { FollowUpFields } from '@/components/appointments/FollowUpFields'
import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import { formatLongDate } from '@/lib/datetime'
import type { Appointment } from '@/services/appointments'
import {
  followUpProblem,
  getFollowUp,
  reminderLabel,
  saveFollowUp,
  toFollowUpValue,
  type FollowUp,
  type FollowUpValue,
} from '@/services/followUps'
import { errorMessage } from '@/services/http'

interface FollowUpDialogProps {
  appointment: Appointment
  onClose: () => void
}

/**
 * The follow-up of a completed visit. A doctor can set, change or withdraw
 * it; everyone else sees what was recorded.
 */
export function FollowUpDialog({ appointment, onClose }: FollowUpDialogProps) {
  const queryClient = useQueryClient()
  const query = useQuery({
    queryKey: ['appointments', 'follow-up', appointment.id],
    queryFn: ({ signal }) => getFollowUp(appointment.id, signal),
    staleTime: 0,
  })
  // Null until the doctor changes something; the saved value shows until then.
  const [edited, setEdited] = useState<FollowUpValue | null>(null)
  const [problem, setProblem] = useState<string | null>(null)

  const mutation = useMutation({
    mutationFn: (value: FollowUpValue) => saveFollowUp(appointment.id, value),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['appointments'] })
      onClose()
    },
  })

  const saved = query.data
  const canEdit = saved?.canEdit ?? false
  const value = edited ?? (saved ? toFollowUpValue(saved) : null)

  const save = () => {
    if (!value) return
    const found = followUpProblem(value)
    setProblem(found)
    if (!found) mutation.mutate(value)
  }

  return (
    <Dialog
      title="Follow-up"
      description={
        <>
          {appointment.patient.fullName} with {appointment.doctor.fullName}.
        </>
      }
      onClose={onClose}
      dismissable={!mutation.isPending}
      footer={
        canEdit ? (
          <>
            <Button variant="outline" onClick={onClose} disabled={mutation.isPending}>
              Cancel
            </Button>
            <Button onClick={save} disabled={mutation.isPending || !value}>
              {mutation.isPending ? 'Saving…' : 'Save follow-up'}
            </Button>
          </>
        ) : (
          <Button variant="outline" onClick={onClose}>
            Close
          </Button>
        )
      }
    >
      {query.isPending && <p className="text-sm text-muted-foreground">Loading…</p>}
      {query.isError && <Alert title="The follow-up could not be loaded">{errorMessage(query.error)}</Alert>}
      {saved && value && canEdit && (
        <FollowUpFields
          value={value}
          disabled={mutation.isPending}
          onChange={(next) => {
            setEdited(next)
            setProblem(null)
          }}
        />
      )}
      {saved && !canEdit && <FollowUpSummary followUp={saved} />}
      {problem && (
        <p role="alert" className="mt-3 text-sm text-destructive">
          {problem}
        </p>
      )}
      {mutation.isError && (
        <div className="mt-3">
          <Alert title="The follow-up was not saved">{errorMessage(mutation.error)}</Alert>
        </div>
      )}
    </Dialog>
  )
}

function FollowUpSummary({ followUp }: { followUp: FollowUp }) {
  if (!followUp.required || !followUp.followUpDate) {
    return <p className="text-sm text-muted-foreground">No follow-up was asked for at this visit.</p>
  }
  return (
    <dl className="grid gap-3 text-sm">
      <div>
        <dt className="font-medium">Follow-up date</dt>
        <dd className="text-muted-foreground">{formatLongDate(followUp.followUpDate)}</dd>
      </div>
      {followUp.instructions && (
        <div>
          <dt className="font-medium">Follow-up instructions</dt>
          <dd className="whitespace-pre-wrap text-muted-foreground">{followUp.instructions}</dd>
        </div>
      )}
      <div>
        <dt className="font-medium">Remind the patient</dt>
        <dd className="text-muted-foreground">{reminderLabel(followUp.reminderDaysBefore)}</dd>
      </div>
    </dl>
  )
}
