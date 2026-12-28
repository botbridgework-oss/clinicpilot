import { Loader2 } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'

import { PatientPicker } from '@/components/appointments/PatientPicker'
import { PageHeader } from '@/components/PageHeader'
import { Alert } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Input, Select, Textarea } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useBookAppointment, useDoctors, useSlots } from '@/hooks/useAppointments'
import { usePatient } from '@/hooks/usePatients'
import { addDays, formatLongDate, formatTime, isIsoDate } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { ApiError, errorMessage } from '@/services/http'
import type { Patient } from '@/services/patients'

const MAX_DAYS_AHEAD = 90

type PickedPatient = Pick<Patient, 'id' | 'fullName' | 'patientCode' | 'phone'>

/**
 * Book a time with a doctor, or add a walk-in to today's queue.
 * Optional query parameters pre-fill the form: patientId, doctorId, date,
 * and walkIn=1.
 */
export function BookAppointmentPage() {
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const today = todayIsoDate()

  const [walkIn, setWalkIn] = useState(searchParams.get('walkIn') === '1')
  const [patient, setPatient] = useState<PickedPatient | null>(null)
  const [doctorId, setDoctorId] = useState(searchParams.get('doctorId') ?? '')
  const dateParam = searchParams.get('date')
  const [date, setDate] = useState(isIsoDate(dateParam) && dateParam >= today ? dateParam : today)
  const [slotTime, setSlotTime] = useState('')
  const [reason, setReason] = useState('')
  const [formError, setFormError] = useState<string | null>(null)

  // A patient passed in the URL (from the patient's page) is loaded once.
  const presetPatientId = searchParams.get('patientId') ?? undefined
  const presetPatient = usePatient(presetPatientId)
  useEffect(() => {
    if (presetPatient.data) setPatient((current) => current ?? presetPatient.data)
  }, [presetPatient.data])

  const doctors = useDoctors()
  // With a single doctor there is nothing to choose.
  useEffect(() => {
    if (!doctorId && doctors.data?.length === 1) setDoctorId(doctors.data[0].id)
  }, [doctorId, doctors.data])

  const slots = useSlots(walkIn ? undefined : doctorId || undefined, walkIn ? undefined : date)
  const book = useBookAppointment()

  // A chosen time only makes sense for the doctor and date it was chosen on.
  useEffect(() => setSlotTime(''), [doctorId, date, walkIn])

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    if (!patient) return setFormError('Choose a patient.')
    if (!doctorId) return setFormError('Choose a doctor.')
    if (!walkIn && !slotTime) return setFormError('Choose a time.')
    setFormError(null)

    const trimmedReason = reason.trim() || null
    book.mutate(
      walkIn
        ? { type: 'WALK_IN', patientId: patient.id, doctorId, reason: trimmedReason }
        : {
            type: 'SCHEDULED',
            patientId: patient.id,
            doctorId,
            appointmentDate: date,
            slotTime,
            reason: trimmedReason,
          },
      {
        onSuccess: (appointment) =>
          navigate(walkIn ? '/queue' : `/appointments?date=${appointment.appointmentDate}`, { replace: true }),
        onError: (error) => {
          // The time went to someone else: the slots are refetched; make the user pick again.
          if (error instanceof ApiError && error.code === 'SLOT_TAKEN') setSlotTime('')
        },
      },
    )
  }

  const freeSlots = slots.data?.slots.filter((slot) => slot.available).length ?? 0

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title={walkIn ? 'Add walk-in' : 'Book appointment'}
        back={walkIn ? { to: '/queue', label: 'Queue' } : { to: '/appointments', label: 'Appointments' }}
      />

      <form onSubmit={handleSubmit} noValidate className="space-y-5">
        {formError && <Alert title={formError} />}
        {book.isError && <BookingError error={book.error} />}

        <div role="group" aria-label="Appointment type" className="grid grid-cols-2 gap-2 rounded-lg bg-muted p-1">
          {[
            { value: false, label: 'Book a time' },
            { value: true, label: 'Walk-in now' },
          ].map((option) => (
            <button
              key={option.label}
              type="button"
              aria-pressed={walkIn === option.value}
              onClick={() => setWalkIn(option.value)}
              className={cn(
                'rounded-md px-3 py-2 text-sm font-medium transition-colors',
                walkIn === option.value ? 'bg-card shadow-xs' : 'text-muted-foreground hover:text-foreground',
              )}
            >
              {option.label}
            </button>
          ))}
        </div>

        <Card>
          <CardHeader>
            <CardTitle>Patient</CardTitle>
          </CardHeader>
          <CardContent>
            {presetPatientId && presetPatient.isPending && !patient ? (
              <Skeleton className="h-14" />
            ) : (
              <PatientPicker selected={patient} onSelect={setPatient} />
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>{walkIn ? 'Doctor' : 'Doctor and time'}</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <div className={cn('grid gap-4', !walkIn && 'sm:grid-cols-2')}>
              <div>
                <label htmlFor="book-doctor" className="mb-1.5 block text-sm font-medium">
                  Doctor
                </label>
                <Select id="book-doctor" value={doctorId} onChange={(event) => setDoctorId(event.target.value)}>
                  <option value="">Select doctor</option>
                  {doctors.data?.map((doctor) => (
                    <option key={doctor.id} value={doctor.id}>
                      {doctor.fullName}
                      {doctor.specialization ? ` (${doctor.specialization})` : ''}
                    </option>
                  ))}
                </Select>
                {doctors.isError && (
                  <p role="alert" className="mt-1.5 text-sm text-destructive">
                    {errorMessage(doctors.error)}
                  </p>
                )}
              </div>
              {!walkIn && (
                <div>
                  <label htmlFor="book-date" className="mb-1.5 block text-sm font-medium">
                    Date
                  </label>
                  <Input
                    id="book-date"
                    type="date"
                    min={today}
                    max={addDays(today, MAX_DAYS_AHEAD)}
                    value={date}
                    onChange={(event) => {
                      if (isIsoDate(event.target.value)) setDate(event.target.value)
                    }}
                  />
                </div>
              )}
            </div>

            {walkIn ? (
              <p className="text-sm text-muted-foreground">
                The patient joins today's queue straight away and gets the next token number.
              </p>
            ) : (
              <div>
                <p id="book-slots-label" className="mb-1.5 text-sm font-medium">
                  Time
                  {slots.data?.working && (
                    <span className="ml-2 font-normal text-muted-foreground">
                      {freeSlots} of {slots.data.slots.length} free
                    </span>
                  )}
                </p>
                {!doctorId ? (
                  <p className="text-sm text-muted-foreground">Choose a doctor to see the free times.</p>
                ) : slots.isPending ? (
                  <div role="status" aria-label="Loading times" className="grid grid-cols-3 gap-2 sm:grid-cols-6">
                    {Array.from({ length: 6 }, (_, index) => (
                      <Skeleton key={index} className="h-10" />
                    ))}
                  </div>
                ) : slots.isError ? (
                  <p role="alert" className="text-sm text-destructive">
                    {errorMessage(slots.error)}{' '}
                    <button type="button" className="font-medium underline" onClick={() => void slots.refetch()}>
                      Try again
                    </button>
                  </p>
                ) : !slots.data.working ? (
                  <p className="text-sm text-muted-foreground">
                    The doctor does not see patients on {formatLongDate(date)}. Choose another date.
                  </p>
                ) : (
                  <div
                    role="group"
                    aria-labelledby="book-slots-label"
                    className="grid grid-cols-3 gap-2 sm:grid-cols-4 md:grid-cols-6"
                  >
                    {slots.data.slots.map((slot) => {
                      const selected = slot.time === slotTime
                      return (
                        <button
                          key={slot.time}
                          type="button"
                          disabled={!slot.available}
                          aria-pressed={selected}
                          onClick={() => setSlotTime(slot.time)}
                          className={cn(
                            'h-10 rounded-md border text-sm font-medium tabular-nums transition-colors',
                            selected
                              ? 'border-primary bg-primary text-primary-foreground'
                              : slot.available
                                ? 'border-input bg-card hover:bg-muted'
                                : 'cursor-not-allowed border-border bg-muted text-muted-foreground line-through',
                          )}
                        >
                          {formatTime(slot.time)}
                        </button>
                      )
                    })}
                  </div>
                )}
              </div>
            )}

            <div>
              <label htmlFor="book-reason" className="mb-1.5 block text-sm font-medium">
                Reason for visit <span className="font-normal text-muted-foreground">(optional)</span>
              </label>
              <Textarea
                id="book-reason"
                rows={2}
                maxLength={500}
                value={reason}
                onChange={(event) => setReason(event.target.value)}
              />
            </div>
          </CardContent>
        </Card>

        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Link to={walkIn ? '/queue' : '/appointments'} className={buttonVariants({ variant: 'outline' })}>
            Cancel
          </Link>
          <Button type="submit" disabled={book.isPending}>
            {book.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
            {book.isPending ? 'Saving…' : walkIn ? 'Add to queue' : 'Book appointment'}
          </Button>
        </div>
      </form>
    </div>
  )
}

function BookingError({ error }: { error: unknown }) {
  if (error instanceof ApiError && error.code === 'SLOT_TAKEN') {
    return (
      <Alert tone="warning" title="That time was just taken">
        Someone else booked it a moment ago. The free times have been updated; please choose another.
      </Alert>
    )
  }
  if (error instanceof ApiError && error.code === 'DUPLICATE_APPOINTMENT') {
    return (
      <Alert tone="warning" title="This patient is already booked">
        {error.message}
      </Alert>
    )
  }
  if (error instanceof ApiError && error.fieldErrors.length > 0) {
    return (
      <Alert title="The appointment could not be booked">
        <ul className="list-disc pl-5">
          {error.fieldErrors.map((fieldError) => (
            <li key={fieldError.field}>{fieldError.message}</li>
          ))}
        </ul>
      </Alert>
    )
  }
  return <Alert title="The appointment could not be booked">{errorMessage(error)}</Alert>
}
