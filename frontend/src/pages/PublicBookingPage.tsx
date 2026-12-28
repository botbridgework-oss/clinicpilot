import { useQuery } from '@tanstack/react-query'
import { Loader2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router'

import { FreeTimePicker, type ChosenTime } from '@/components/booking/FreeTimePicker'
import { PublicShell } from '@/components/booking/PublicShell'
import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { GENDER_LABELS } from '@/lib/format'
import { formatPhone, isValidIndianMobile } from '@/lib/phone'
import { ApiError, errorMessage } from '@/services/http'
import { bookOnline, getBookingPage, getFreeTimes } from '@/services/onlineBooking'
import { GENDERS, type Gender } from '@/services/patients'

type Errors = Partial<Record<'fullName' | 'phone' | 'gender' | 'doctorId' | 'date' | 'time', string>>

const NO_TIME: ChosenTime = { date: '', time: '' }

/**
 * Booking by the patient, from the clinic's QR code or link. Public: there is
 * no sign-in. Once booked, the patient is taken to the private page of that
 * booking.
 */
export function PublicBookingPage() {
  const { token = '' } = useParams()
  const [searchParams] = useSearchParams()
  const navigate = useNavigate()
  const page = useQuery({
    queryKey: ['public-booking', token],
    queryFn: ({ signal }) => getBookingPage(token, signal),
    retry: false,
  })
  const doctors = page.data?.doctors ?? []

  const [fullName, setFullName] = useState('')
  const [phone, setPhone] = useState('')
  const [gender, setGender] = useState('')
  const [chosenDoctor, setChosenDoctor] = useState('')
  const [chosen, setChosen] = useState<ChosenTime>(NO_TIME)
  const [whatsappOptIn, setWhatsappOptIn] = useState(false)
  const [leaveBlank, setLeaveBlank] = useState('')
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  // With one doctor there is nothing to choose.
  const doctorId = chosenDoctor || (doctors.length === 1 ? doctors[0].id : '')
  const freeTimes = useQuery({
    queryKey: ['public-booking', token, 'free-times', doctorId],
    queryFn: ({ signal }) => getFreeTimes(token, doctorId, signal),
    enabled: doctorId !== '',
    staleTime: 0,
  })

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setFailure(null)
    const problems: Errors = {}
    if (!fullName.trim()) problems.fullName = 'Name is required'
    // A demonstration clinic also accepts the unreachable test range; the server decides.
    if (!isValidIndianMobile(phone, true)) problems.phone = 'Enter a valid 10-digit Indian mobile number'
    if (!gender) problems.gender = 'Gender is required'
    if (!doctorId) problems.doctorId = 'Choose a doctor'
    else if (!chosen.date) problems.date = 'Choose a date'
    else if (!chosen.time) problems.time = 'Choose a time'
    setErrors(problems)
    if (Object.keys(problems).length > 0) return

    setSubmitting(true)
    try {
      const { manageToken } = await bookOnline(token, {
        fullName: fullName.trim(),
        phone: phone.trim(),
        gender: gender as Gender,
        doctorId,
        ...chosen,
        whatsappOptIn,
        fromQr: searchParams.get('from') === 'qr',
        leaveBlank,
      })
      void navigate(`/booking/${manageToken}`, { replace: true, state: { justBooked: true } })
    } catch (error) {
      if (error instanceof ApiError && error.fieldErrors.length > 0) {
        setErrors(Object.fromEntries(error.fieldErrors.map((problem) => [problem.field, problem.message])))
      } else {
        setFailure(errorMessage(error))
      }
      if (error instanceof ApiError && error.code === 'SLOT_TAKEN') {
        setChosen({ date: chosen.date, time: '' })
        void freeTimes.refetch()
      }
    } finally {
      setSubmitting(false)
    }
  }

  if (page.isPending) {
    return (
      <PublicShell title="Book an appointment">
        <div role="status" aria-label="Loading">
          <Skeleton className="h-64" />
        </div>
      </PublicShell>
    )
  }
  if (page.isError) {
    const notInUse = page.error instanceof ApiError && page.error.status === 404
    return (
      <PublicShell title="Book an appointment">
        <Alert tone="warning" title={notInUse ? 'Online booking is not available' : 'The page could not be loaded'}>
          {notInUse ? 'Please call the clinic to book.' : errorMessage(page.error)}
        </Alert>
      </PublicShell>
    )
  }

  return (
    <PublicShell title={page.data.clinicName} subtitle="Book an appointment">
      <Card>
        <CardContent className="py-6">
          <form onSubmit={(event) => void handleSubmit(event)} noValidate className="space-y-4">
            {failure && <Alert title="The appointment was not booked">{failure}</Alert>}
            {doctors.length > 1 && (
              <Field label="Doctor" required error={errors.doctorId}>
                {(props) => (
                  <Select
                    {...props}
                    value={doctorId}
                    onChange={(event) => {
                      setChosenDoctor(event.target.value)
                      setChosen(NO_TIME)
                    }}
                  >
                    <option value="">Select doctor</option>
                    {doctors.map((doctor) => (
                      <option key={doctor.id} value={doctor.id}>
                        {doctor.fullName}
                        {doctor.specialization ? ` (${doctor.specialization})` : ''}
                      </option>
                    ))}
                  </Select>
                )}
              </Field>
            )}
            {doctors.length === 1 && (
              <p className="text-sm">
                <span className="text-muted-foreground">Doctor: </span>
                <span className="font-medium">{doctors[0].fullName}</span>
              </p>
            )}
            {doctorId && <FreeTimePicker days={freeTimes} value={chosen} onChange={setChosen} errors={errors} />}

            <Field label="Patient's full name" required error={errors.fullName}>
              {(props) => (
                <Input
                  {...props}
                  maxLength={120}
                  autoComplete="name"
                  value={fullName}
                  onChange={(event) => setFullName(event.target.value)}
                />
              )}
            </Field>
            <Field label="Mobile number" required hint="10-digit Indian mobile number" error={errors.phone}>
              {(props) => (
                <Input
                  {...props}
                  type="tel"
                  inputMode="numeric"
                  maxLength={20}
                  autoComplete="tel-national"
                  value={phone}
                  onChange={(event) => setPhone(event.target.value)}
                />
              )}
            </Field>
            <Field label="Gender" required error={errors.gender}>
              {(props) => (
                <Select {...props} value={gender} onChange={(event) => setGender(event.target.value)}>
                  <option value="">Select gender</option>
                  {GENDERS.map((option) => (
                    <option key={option} value={option}>
                      {GENDER_LABELS[option]}
                    </option>
                  ))}
                </Select>
              )}
            </Field>
            <label className="flex items-start gap-3 rounded-md border border-border p-3">
              <input
                type="checkbox"
                className="mt-1"
                checked={whatsappOptIn}
                onChange={(event) => setWhatsappOptIn(event.target.checked)}
              />
              <span className="text-sm">
                <span className="block font-medium">Send me appointment reminders on WhatsApp</span>
                <span className="text-muted-foreground">Optional. You can ask the clinic to stop at any time.</span>
              </span>
            </label>
            {/* Out of sight for people and screen readers; programs that fill in every field give themselves away. */}
            <div aria-hidden="true" className="absolute -left-[9999px]">
              <input
                name="leaveBlank"
                tabIndex={-1}
                autoComplete="off"
                value={leaveBlank}
                onChange={(event) => setLeaveBlank(event.target.value)}
              />
            </div>
            <Button type="submit" size="lg" className="w-full" disabled={submitting}>
              {submitting && <Loader2 className="animate-spin" aria-hidden="true" />}
              {submitting ? 'Booking…' : 'Book appointment'}
            </Button>
          </form>
        </CardContent>
      </Card>
      <p className="mt-4 text-center text-sm text-muted-foreground">
        Need help? Call{' '}
        <a className="font-medium underline" href={`tel:${page.data.clinicPhone}`}>
          {formatPhone(page.data.clinicPhone)}
        </a>
      </p>
    </PublicShell>
  )
}
