import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, Copy } from 'lucide-react'
import { useState } from 'react'
import { useLocation, useParams } from 'react-router'

import { FreeTimePicker, type ChosenTime } from '@/components/booking/FreeTimePicker'
import { PublicShell } from '@/components/booking/PublicShell'
import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { formatLongDate, formatTime } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { STATUS_LABELS } from '@/services/appointments'
import { ApiError, errorMessage } from '@/services/http'
import {
  getBooking,
  getFreeTimesForBooking,
  requestCancellation,
  requestReschedule,
  type BookingView,
} from '@/services/onlineBooking'

/**
 * One online booking, opened by its private link: the confirmation right
 * after booking, and later the place to ask for a change. It never shows who
 * the patient is. Changes are requests; the front desk decides.
 */
export function ManageBookingPage() {
  const { manageToken = '' } = useParams()
  const location = useLocation()
  const justBooked = Boolean((location.state as { justBooked?: boolean } | null)?.justBooked)
  const queryClient = useQueryClient()
  const queryKey = ['my-booking', manageToken]
  const booking = useQuery({
    queryKey,
    queryFn: ({ signal }) => getBooking(manageToken, signal),
    retry: false,
    staleTime: 0,
    // On the day, the queue moves while the patient waits.
    refetchInterval: ({ state }) =>
      state.data?.date === todayIsoDate() && ['BOOKED', 'CHECKED_IN'].includes(state.data.status) ? 20_000 : false,
  })
  const [asking, setAsking] = useState<'cancel' | 'reschedule' | null>(null)
  const [copied, setCopied] = useState(false)

  if (booking.isPending) {
    return (
      <PublicShell title="Your appointment">
        <div role="status" aria-label="Loading">
          <Skeleton className="h-48" />
        </div>
      </PublicShell>
    )
  }
  if (booking.isError) {
    const unknown = booking.error instanceof ApiError && booking.error.status === 404
    return (
      <PublicShell title="Your appointment">
        <Alert tone="warning" title={unknown ? 'This link is not valid' : 'The page could not be loaded'}>
          {unknown ? 'Please call the clinic about your appointment.' : errorMessage(booking.error)}
        </Alert>
      </PublicShell>
    )
  }

  const view = booking.data
  return (
    <PublicShell title={view.clinicName} subtitle="Your appointment">
      <Card>
        <CardContent className="space-y-4 py-6">
          {justBooked && view.status === 'BOOKED' && !view.lastRequest && (
            <div role="status" className="flex flex-col items-center text-center">
              <CheckCircle2 className="size-12 text-success" aria-hidden="true" />
              <p className="mt-3 text-lg font-semibold">Your appointment is booked</p>
            </div>
          )}
          <QueuePlace view={view} />
          <dl className="space-y-2 text-sm">
            <Line label="Doctor" value={view.doctorName} />
            <Line label="Date" value={formatLongDate(view.date)} />
            <Line label="Time" value={formatTime(view.time)} />
            <Line label="Status" value={STATUS_LABELS[view.status]} />
          </dl>
          <RequestStatus view={view} />

          {asking ? (
            <ChangeForm
              key={asking}
              kind={asking}
              manageToken={manageToken}
              onClose={() => setAsking(null)}
              onSent={(updated) => {
                queryClient.setQueryData(queryKey, updated)
                setAsking(null)
              }}
            />
          ) : (
            view.canRequestChange && (
              <div className="grid gap-2 sm:grid-cols-2">
                {view.canReschedule && (
                  <Button variant="outline" onClick={() => setAsking('reschedule')}>
                    Ask to reschedule
                  </Button>
                )}
                <Button variant="outline" onClick={() => setAsking('cancel')}>
                  Ask to cancel
                </Button>
              </div>
            )
          )}

          <div className="border-t border-border pt-4 text-sm text-muted-foreground">
            <p>Save this page&apos;s link. It is the only way to see or change this booking online.</p>
            <Button
              variant="outline"
              size="sm"
              className="mt-2"
              onClick={() =>
                void navigator.clipboard
                  .writeText(`${window.location.origin}/booking/${manageToken}`)
                  .then(() => setCopied(true))
              }
            >
              <Copy aria-hidden="true" />
              {copied ? 'Copied' : 'Copy link'}
            </Button>
          </div>
        </CardContent>
      </Card>
      <p className="mt-4 text-center text-sm text-muted-foreground">
        Clinic:{' '}
        <a className="font-medium underline" href={`tel:${view.clinicPhone}`}>
          {formatPhone(view.clinicPhone)}
        </a>
      </p>
    </PublicShell>
  )
}

/** The patient's token and how many are waiting before them. */
function QueuePlace({ view }: { view: BookingView }) {
  if (view.status === 'BOOKED' && view.date === todayIsoDate()) {
    return (
      <p className="rounded-md bg-muted px-3 py-2 text-sm">
        When you arrive, check in at the reception. Your token and place in the queue will then show here.
      </p>
    )
  }
  if (!view.queue) return null
  const { token, ahead, nowSeeing } = view.queue
  return (
    <section aria-label="Your place in the queue" className="rounded-lg bg-primary-soft p-4 text-center">
      <p className="text-sm font-medium text-primary-hover">Your token</p>
      <p className="text-5xl font-bold tabular-nums text-primary-hover">{token}</p>
      <p role="status" className="mt-2 text-lg font-semibold">
        {view.status === 'IN_CONSULTATION'
          ? 'It is your turn. Please go in.'
          : ahead === 0
            ? 'You are next'
            : `${ahead} ${ahead === 1 ? 'person' : 'people'} waiting ahead of you`}
      </p>
      {view.status !== 'IN_CONSULTATION' && (
        <p className="mt-1 text-sm text-muted-foreground">
          {nowSeeing !== null && `Now with the doctor: token ${nowSeeing}. `}
          This updates by itself. The order can change, so please stay close to the clinic.
        </p>
      )}
    </section>
  )
}

function Line({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex justify-between gap-4">
      <dt className="text-muted-foreground">{label}</dt>
      <dd className="text-right font-medium">{value}</dd>
    </div>
  )
}

function RequestStatus({ view }: { view: BookingView }) {
  const last = view.lastRequest
  if (!last || view.status !== 'BOOKED') return null
  const what =
    last.type === 'CANCEL'
      ? 'cancel this appointment'
      : `move it to ${formatLongDate(last.requestedDate as string)}, ${formatTime(last.requestedTime as string)}`
  if (last.status === 'PENDING') {
    return (
      <Alert tone="warning" title="Waiting for the clinic">
        You asked to {what}. Your appointment stays as it is until the clinic accepts.
      </Alert>
    )
  }
  if (last.status === 'DECLINED') {
    return (
      <Alert tone="warning" title="The clinic could not make this change">
        You asked to {what}. Your appointment is unchanged. Please call the clinic if you need help.
      </Alert>
    )
  }
  return <p className="text-sm text-success">The clinic accepted your change.</p>
}

function ChangeForm({
  kind,
  manageToken,
  onClose,
  onSent,
}: {
  kind: 'cancel' | 'reschedule'
  manageToken: string
  onClose: () => void
  onSent: (view: BookingView) => void
}) {
  const [chosen, setChosen] = useState<ChosenTime>({ date: '', time: '' })
  const [note, setNote] = useState('')
  const [errors, setErrors] = useState<{ date?: string; time?: string }>({})
  const freeTimes = useQuery({
    queryKey: ['my-booking', manageToken, 'free-times'],
    queryFn: ({ signal }) => getFreeTimesForBooking(manageToken, signal),
    enabled: kind === 'reschedule',
    staleTime: 0,
  })
  const send = useMutation({
    mutationFn: () =>
      kind === 'cancel'
        ? requestCancellation(manageToken, note.trim() || null)
        : requestReschedule(manageToken, { ...chosen, note: note.trim() || null }),
    onSuccess: onSent,
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'SLOT_TAKEN') {
        setChosen({ date: chosen.date, time: '' })
        void freeTimes.refetch()
      }
    },
  })

  function submit() {
    if (kind === 'reschedule') {
      const problems = !chosen.date ? { date: 'Choose a date' } : !chosen.time ? { time: 'Choose a time' } : {}
      setErrors(problems)
      if (Object.keys(problems).length > 0) return
    }
    send.mutate()
  }

  return (
    <section aria-label={kind === 'cancel' ? 'Ask to cancel' : 'Ask to reschedule'} className="space-y-4 border-t border-border pt-4">
      {kind === 'reschedule' && (
        <FreeTimePicker days={freeTimes} value={chosen} onChange={setChosen} errors={errors} />
      )}
      <Field label="Message to the clinic (optional)">
        {(props) => <Input {...props} maxLength={300} value={note} onChange={(event) => setNote(event.target.value)} />}
      </Field>
      {send.isError && (
        <Alert title="Your request was not sent">
          {send.error instanceof ApiError && send.error.fieldErrors.length > 0
            ? send.error.fieldErrors[0].message
            : errorMessage(send.error)}
        </Alert>
      )}
      <div className="grid gap-2 sm:grid-cols-2">
        <Button variant="outline" disabled={send.isPending} onClick={onClose}>
          Go back
        </Button>
        <Button disabled={send.isPending} onClick={submit}>
          {send.isPending ? 'Sending…' : 'Send request'}
        </Button>
      </div>
    </section>
  )
}
