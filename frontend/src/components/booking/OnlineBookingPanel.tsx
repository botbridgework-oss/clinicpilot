import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CalendarCheck2 } from 'lucide-react'
import { Link } from 'react-router'

import { Alert } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { formatLongDate, formatTime } from '@/lib/datetime'
import { formatDateTime } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { SOURCE_LABELS } from '@/services/appointments'
import { ApiError, errorMessage } from '@/services/http'
import { answerChangeRequest, getBookingDesk, type ChangeRequestRow } from '@/services/onlineBooking'

const LIST_LIMIT = 5

/**
 * What patients did online: change requests to answer, and the newest
 * bookings. Shows nothing when there is neither.
 */
export function OnlineBookingPanel({ doctorId }: { doctorId?: string }) {
  const queryClient = useQueryClient()
  const desk = useQuery({
    queryKey: ['online-booking', 'desk', doctorId],
    queryFn: ({ signal }) => getBookingDesk(doctorId, signal),
    // Patients book from their own phones.
    refetchInterval: 30_000,
    staleTime: 0,
  })
  const answer = useMutation({
    mutationFn: (input: { id: string; answer: 'accept' | 'decline' }) => answerChangeRequest(input.id, input.answer),
    onSettled: () =>
      Promise.all(
        ['online-booking', 'appointments', 'reports'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })),
      ),
  })

  if (desk.isError) {
    return (
      <div className="mb-4">
        <Alert title="Online bookings could not be loaded">{errorMessage(desk.error)}</Alert>
      </div>
    )
  }
  const requests = desk.data?.requests ?? []
  const bookings = desk.data?.bookings ?? []
  if (requests.length === 0 && bookings.length === 0 && !answer.isError) return null

  return (
    <Card className="mb-4">
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <CalendarCheck2 className="size-5 text-primary" aria-hidden="true" />
          Online bookings <span className="font-normal tabular-nums text-muted-foreground">{bookings.length}</span>
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-4">
        {answer.isError && (
          <Alert title="The request was not answered">
            {answer.error instanceof ApiError && answer.error.code === 'SLOT_TAKEN'
              ? 'The new time has been booked by someone else. The appointment is unchanged; decline the request or call the patient.'
              : answer.error instanceof ApiError && answer.error.fieldErrors.length > 0
                ? answer.error.fieldErrors[0].message
                : errorMessage(answer.error)}
          </Alert>
        )}
        {requests.length > 0 && (
          <ul aria-label="Change requests" className="divide-y divide-border rounded-md border border-warning/30">
            {requests.map((request) => (
              <RequestRow
                key={request.id}
                request={request}
                busy={answer.isPending}
                onAnswer={(choice) => answer.mutate({ id: request.id, answer: choice })}
              />
            ))}
          </ul>
        )}
        {bookings.length > 0 && (
          <ul aria-label="Newest online bookings" className="divide-y divide-border">
            {bookings.slice(0, LIST_LIMIT).map((booking) => (
              <li key={booking.appointmentId} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-2.5 text-sm">
                <div className="min-w-0 flex-1">
                  <Link to={`/patients/${booking.patientId}`} className="font-medium hover:underline">
                    {booking.patientName}
                  </Link>{' '}
                  <span className="text-muted-foreground">{formatPhone(booking.patientPhone)}</span>
                  {booking.bookedName && (
                    <span className="block text-warning">Booked under the name {booking.bookedName}</span>
                  )}
                  <span className="block text-muted-foreground">
                    <Link to={`/appointments?date=${booking.date}`} className="hover:underline">
                      {formatLongDate(booking.date)}, {formatTime(booking.time)}
                    </Link>{' '}
                    · {booking.doctorName} · booked {formatDateTime(booking.bookedAt)}
                  </span>
                </div>
                <Badge variant="primary">{SOURCE_LABELS[booking.source]}</Badge>
              </li>
            ))}
            {bookings.length > LIST_LIMIT && (
              <li className="py-2.5 text-sm text-muted-foreground">and {bookings.length - LIST_LIMIT} more</li>
            )}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}

function RequestRow({
  request,
  busy,
  onAnswer,
}: {
  request: ChangeRequestRow
  busy: boolean
  onAnswer: (answer: 'accept' | 'decline') => void
}) {
  return (
    <li className="flex flex-col gap-2 p-3 text-sm sm:flex-row sm:items-center sm:justify-between">
      <div className="min-w-0">
        <p>
          <Link to={`/patients/${request.patientId}`} className="font-medium hover:underline">
            {request.patientName}
          </Link>{' '}
          asks to {request.type === 'CANCEL' ? 'cancel' : 'reschedule'}
        </p>
        <p className="text-muted-foreground">
          {formatLongDate(request.date)}, {formatTime(request.time)} · {request.doctorName} ·{' '}
          {formatPhone(request.patientPhone)}
        </p>
        {request.requestedDate && request.requestedTime && (
          <p className="font-medium">
            New time: {formatLongDate(request.requestedDate)}, {formatTime(request.requestedTime)}
          </p>
        )}
        {request.note && <p className="text-muted-foreground">“{request.note}”</p>}
      </div>
      <div className="flex shrink-0 gap-2">
        <Button
          size="sm"
          variant="outline"
          disabled={busy}
          aria-label={`Decline: ${request.patientName}`}
          onClick={() => onAnswer('decline')}
        >
          Decline
        </Button>
        <Button
          size="sm"
          disabled={busy}
          aria-label={`Accept: ${request.patientName}`}
          onClick={() => onAnswer('accept')}
        >
          {request.type === 'CANCEL' ? 'Cancel appointment' : 'Move appointment'}
        </Button>
      </div>
    </li>
  )
}
