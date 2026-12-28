import { useCallback, useState, type ReactNode } from 'react'

import { BillingDialog } from '@/components/appointments/BillingDialog'
import { CancelDialog } from '@/components/appointments/CancelDialog'
import { CompleteDialog } from '@/components/appointments/CompleteDialog'
import { FollowUpDialog } from '@/components/appointments/FollowUpDialog'
import { Alert } from '@/components/StateViews'
import { useAppointmentAction } from '@/hooks/useAppointments'
import { errorMessage } from '@/services/http'
import type { Appointment, AppointmentAction, StatusChangeDetails } from '@/services/appointments'

/**
 * Shared by the queue and the calendar: runs a status change, asks for
 * confirmation before cancelling or completing, and reports a failure (for
 * example when someone else changed the appointment first).
 *
 * Render `feedback` above the list and `dialog` anywhere in the page.
 */
export function useAppointmentActions() {
  const mutation = useAppointmentAction()
  const [confirming, setConfirming] = useState<{ kind: 'cancel' | 'complete'; appointment: Appointment } | null>(
    null,
  )
  const [failure, setFailure] = useState<string | null>(null)
  const [billing, setBilling] = useState<Appointment | null>(null)
  const closeBilling = useCallback(() => setBilling(null), [])
  const [followUp, setFollowUp] = useState<Appointment | null>(null)
  const closeFollowUp = useCallback(() => setFollowUp(null), [])

  const run = useCallback(
    (appointment: Appointment, action: AppointmentAction, details?: StatusChangeDetails) => {
      setFailure(null)
      mutation.mutate(
        { id: appointment.id, action, details },
        {
          onSuccess: () => setConfirming(null),
          onError: (error) => {
            setConfirming(null)
            setFailure(`${appointment.patient.fullName}: ${errorMessage(error)}`)
          },
        },
      )
    },
    [mutation],
  )

  const onAction = useCallback(
    (appointment: Appointment, action: AppointmentAction) => {
      if (action === 'cancel' || action === 'complete') {
        setFailure(null)
        setConfirming({ kind: action, appointment })
      } else {
        run(appointment, action)
      }
    },
    [run],
  )

  const closeDialog = useCallback(() => setConfirming(null), [])

  const feedback: ReactNode = failure ? (
    <div className="mb-4">
      <Alert title="The appointment was not changed">{failure}</Alert>
    </div>
  ) : null

  let dialog: ReactNode = null
  if (confirming?.kind === 'cancel') {
    dialog = (
      <CancelDialog
        appointment={confirming.appointment}
        isSubmitting={mutation.isPending}
        onConfirm={(reason) => run(confirming.appointment, 'cancel', { reason })}
        onClose={closeDialog}
      />
    )
  } else if (confirming?.kind === 'complete') {
    dialog = (
      <CompleteDialog
        appointment={confirming.appointment}
        isSubmitting={mutation.isPending}
        onConfirm={(entered) =>
          run(
            confirming.appointment,
            'complete',
            entered.required
              ? {
                  followUpDate: entered.date,
                  ...(entered.instructions.trim() ? { followUpInstructions: entered.instructions.trim() } : {}),
                  reminderDaysBefore: entered.reminderDays,
                }
              : undefined,
          )
        }
        onClose={closeDialog}
      />
    )
  }

  if (billing) {
    dialog = <BillingDialog appointment={billing} onClose={closeBilling} />
  }

  if (followUp) {
    dialog = <FollowUpDialog appointment={followUp} onClose={closeFollowUp} />
  }

  return {
    onAction,
    onBilling: setBilling,
    onFollowUp: setFollowUp,
    busyId: mutation.isPending ? (mutation.variables?.id ?? null) : null,
    feedback,
    dialog,
  }
}
