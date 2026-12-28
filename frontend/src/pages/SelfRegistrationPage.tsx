import { useQuery } from '@tanstack/react-query'
import { CalendarPlus, CheckCircle2, Loader2, Stethoscope } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'

import { Alert } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { GENDER_LABELS, todayIsoDate } from '@/lib/format'
import { isValidIndianMobile } from '@/lib/phone'
import { ApiError, errorMessage } from '@/services/http'
import { GENDERS, type Gender } from '@/services/patients'
import { getRegistrationClinic, submitSelfRegistration, type SelfRegistrationInput } from '@/services/selfRegistration'

interface Values {
  fullName: string
  phone: string
  gender: string
  dateOfBirth: string
  ageYears: string
  address: string
  city: string
  pincode: string
  allergies: string
  whatsappOptIn: boolean
}

type Errors = Partial<Record<keyof Values, string>>

const EMPTY: Values = {
  fullName: '',
  phone: '',
  gender: '',
  dateOfBirth: '',
  ageYears: '',
  address: '',
  city: '',
  pincode: '',
  allergies: '',
  whatsappOptIn: false,
}

/**
 * Client-side checks, mirroring the server. The test phone range is not
 * offered here: on a demonstration system the server still accepts it and a
 * real number works everywhere.
 */
export function validateSelfRegistration(values: Values, allowTestRange = false): Errors {
  const errors: Errors = {}
  if (!values.fullName.trim()) errors.fullName = 'Name is required'
  if (!isValidIndianMobile(values.phone, allowTestRange)) errors.phone = 'Enter a valid 10-digit Indian mobile number'
  if (!(GENDERS as readonly string[]).includes(values.gender)) errors.gender = 'Gender is required'
  if (values.dateOfBirth && values.dateOfBirth > todayIsoDate()) errors.dateOfBirth = 'Date of birth cannot be in the future'
  const age = values.ageYears.trim()
  if (age && !(/^[0-9]{1,3}$/.test(age) && Number(age) <= 120)) errors.ageYears = 'Age must be a whole number from 0 to 120'
  if (values.pincode.trim() && !/^[1-9][0-9]{5}$/.test(values.pincode.trim())) errors.pincode = 'PIN code must be 6 digits'
  return errors
}

/**
 * The form a patient opens on their own phone from the clinic's QR code.
 * Public: there is no sign-in and no menu. Submitting does not create a
 * patient record; the front desk confirms it.
 */
export function SelfRegistrationPage() {
  const { token = '' } = useParams()
  const clinic = useQuery({
    queryKey: ['public-registration', token],
    queryFn: ({ signal }) => getRegistrationClinic(token, signal),
    retry: false,
  })
  const [values, setValues] = useState<Values>(EMPTY)
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [sentFor, setSentFor] = useState<string | null>(null)

  const text = (field: Exclude<keyof Values, 'whatsappOptIn'>) => ({
    value: values[field],
    onChange: (event: { target: { value: string } }) =>
      setValues((current) => ({ ...current, [field]: event.target.value })),
  })

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setFailure(null)
    // A demonstration clinic also accepts the unreachable test range; the server decides.
    const problems = validateSelfRegistration(values, true)
    setErrors(problems)
    if (Object.keys(problems).length > 0) return
    const blank = (value: string) => (value.trim() === '' ? null : value.trim())
    const input: SelfRegistrationInput = {
      fullName: values.fullName.trim(),
      phone: values.phone.trim(),
      gender: values.gender as Gender,
      dateOfBirth: values.dateOfBirth || null,
      ageYears: values.dateOfBirth || values.ageYears.trim() === '' ? null : Number(values.ageYears),
      address: blank(values.address),
      city: blank(values.city),
      pincode: blank(values.pincode),
      allergies: blank(values.allergies),
      whatsappOptIn: values.whatsappOptIn,
    }
    setSubmitting(true)
    try {
      await submitSelfRegistration(token, input)
      setSentFor(input.fullName)
      setValues(EMPTY)
    } catch (error) {
      if (error instanceof ApiError && error.fieldErrors.length > 0) {
        setErrors(Object.fromEntries(error.fieldErrors.map((fieldError) => [fieldError.field, fieldError.message])))
      } else {
        setFailure(errorMessage(error))
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="flex min-h-dvh justify-center px-4 py-8">
      <div className="w-full max-w-md">
        <div className="mb-5 flex flex-col items-center text-center">
          <span className="flex size-12 items-center justify-center rounded-xl bg-primary text-primary-foreground">
            <Stethoscope className="size-7" aria-hidden="true" />
          </span>
          {clinic.isPending ? (
            <div role="status" aria-label="Loading" className="mt-4 w-48">
              <Skeleton className="h-8" />
            </div>
          ) : clinic.isSuccess ? (
            <>
              <h1 className="mt-4 text-2xl font-semibold">{clinic.data.clinicName}</h1>
              <p className="mt-1 text-sm text-muted-foreground">New patient registration</p>
            </>
          ) : (
            <h1 className="mt-4 text-2xl font-semibold">Registration</h1>
          )}
        </div>

        {clinic.isError ? (
          <Alert tone="warning" title="This registration link is not in use">
            Please register at the front desk.
          </Alert>
        ) : clinic.isSuccess && sentFor ? (
          <Card>
            <CardContent className="flex flex-col items-center py-8 text-center">
              <CheckCircle2 className="size-12 text-success" aria-hidden="true" />
              <h2 className="mt-4 text-lg font-semibold">Thank you, {sentFor}</h2>
              <p role="status" className="mt-2 text-sm text-muted-foreground">
                Your details have been sent. Please tell the front desk your name so they can confirm your
                registration.
              </p>
              <Button variant="outline" className="mt-6" onClick={() => setSentFor(null)}>
                Register another person
              </Button>
            </CardContent>
          </Card>
        ) : clinic.isSuccess ? (
          <>
          {clinic.data.bookingEnabled && (
            <Card className="mb-4 border-primary/40">
              <CardContent className="flex flex-col gap-3 py-4 text-center">
                <p className="text-sm">Want to choose a date and time? You do not need to register first.</p>
                <Link to={`/book/${token}?from=qr`} className={buttonVariants({ size: 'lg' })}>
                  <CalendarPlus aria-hidden="true" />
                  Book an appointment
                </Link>
              </CardContent>
            </Card>
          )}
          <Card>
            <CardContent className="py-6">
              <form onSubmit={(event) => void handleSubmit(event)} noValidate className="space-y-4">
                {failure && <Alert title="Your details were not sent">{failure}</Alert>}
                <Field label="Full name" required error={errors.fullName}>
                  {(props) => <Input maxLength={120} autoComplete="name" {...props} {...text('fullName')} />}
                </Field>
                <Field label="Mobile number" required hint="10-digit Indian mobile number" error={errors.phone}>
                  {(props) => <Input type="tel" inputMode="numeric" autoComplete="tel-national" {...props} {...text('phone')} />}
                </Field>
                <Field label="Gender" required error={errors.gender}>
                  {(props) => (
                    <Select {...props} {...text('gender')}>
                      <option value="">Select gender</option>
                      {GENDERS.map((gender) => (
                        <option key={gender} value={gender}>
                          {GENDER_LABELS[gender]}
                        </option>
                      ))}
                    </Select>
                  )}
                </Field>
                <div className="grid grid-cols-2 gap-3">
                  <Field label="Date of birth" error={errors.dateOfBirth}>
                    {(props) => <Input type="date" max={todayIsoDate()} {...props} {...text('dateOfBirth')} />}
                  </Field>
                  <Field label="or age in years" error={errors.ageYears}>
                    {(props) => (
                      <Input inputMode="numeric" maxLength={3} disabled={values.dateOfBirth !== ''} {...props} {...text('ageYears')} />
                    )}
                  </Field>
                </div>
                <Field label="Address" error={errors.address}>
                  {(props) => <Input maxLength={500} autoComplete="street-address" {...props} {...text('address')} />}
                </Field>
                <div className="grid grid-cols-2 gap-3">
                  <Field label="City" error={errors.city}>
                    {(props) => <Input maxLength={80} {...props} {...text('city')} />}
                  </Field>
                  <Field label="PIN code" error={errors.pincode}>
                    {(props) => <Input inputMode="numeric" maxLength={6} {...props} {...text('pincode')} />}
                  </Field>
                </div>
                <Field label="Allergies" hint="For example: penicillin. Leave empty if none." error={errors.allergies}>
                  {(props) => <Input maxLength={500} {...props} {...text('allergies')} />}
                </Field>
                <label className="flex items-start gap-3 rounded-md border border-border p-3">
                  <input
                    type="checkbox"
                    className="mt-1"
                    checked={values.whatsappOptIn}
                    onChange={(event) => setValues((current) => ({ ...current, whatsappOptIn: event.target.checked }))}
                  />
                  <span className="text-sm">
                    <span className="block font-medium">Send me appointment reminders on WhatsApp</span>
                    <span className="text-muted-foreground">Optional. You can ask the clinic to stop at any time.</span>
                  </span>
                </label>
                <Button type="submit" size="lg" className="w-full" disabled={submitting}>
                  {submitting && <Loader2 className="animate-spin" aria-hidden="true" />}
                  {submitting ? 'Sending…' : 'Send to the front desk'}
                </Button>
              </form>
            </CardContent>
          </Card>
          </>
        ) : null}
      </div>
    </div>
  )
}
