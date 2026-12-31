import { useQuery } from '@tanstack/react-query'
import { Loader2 } from 'lucide-react'
import { useState, type FormEvent, type HTMLInputTypeAttribute } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'

import { PublicShell } from '@/components/booking/PublicShell'
import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useAuth } from '@/hooks/useAuth'
import { WEEKDAY_NAMES } from '@/lib/datetime'
import { isValidIndianMobile } from '@/lib/phone'
import { validateSessions } from '@/pages/WorkingHoursPage'
import { ApiError, errorMessage } from '@/services/http'
import {
  createClinic,
  getSignupAvailability,
  resendSignupCode,
  startSignup,
  verifySignupCode,
} from '@/services/signup'

type Errors = Record<string, string>

const PHONE_PROBLEM = 'Enter a valid 10-digit Indian mobile number'
const SLOT_LENGTHS = [5, 10, 15, 20, 30, 45, 60]
/** Kept for the tab only, so a reload after verifying does not lose the registration. */
const SETUP_KEY = 'clinicpilot.signup'

/** Splits a failed request into messages under fields and one above the form. */
function readFailure(error: unknown): { errors: Errors; failure: string | null } {
  if (error instanceof ApiError && error.fieldErrors.length > 0) {
    return { errors: Object.fromEntries(error.fieldErrors.map((p) => [p.field, p.message])), failure: null }
  }
  return { errors: {}, failure: errorMessage(error) }
}

/**
 * /register-clinic: a doctor registers a new clinic. Their details, then the
 * code sent to their email, then the clinic; they finish signed in as its owner.
 */
export function RegisterClinicPage() {
  const { user, startSession } = useAuth()
  const navigate = useNavigate()
  const [setupToken, setSetupToken] = useState(() => window.sessionStorage.getItem(SETUP_KEY))
  const [pending, setPending] = useState<{ signupId: string; email: string } | null>(null)
  const availability = useQuery({
    queryKey: ['signup-availability'],
    queryFn: ({ signal }) => getSignupAvailability(signal),
    retry: false,
  })

  if (user) return <Navigate to="/" replace />

  function forget() {
    window.sessionStorage.removeItem(SETUP_KEY)
    setSetupToken(null)
    setPending(null)
  }

  const step = setupToken ? 3 : pending ? 2 : 1
  const titles = ['Your details', 'Verify your email', 'Your clinic']
  return (
    <PublicShell title="Register your clinic" subtitle={`Step ${step} of 3: ${titles[step - 1]}`} poweredBy={false}>
      {availability.isPending ? (
        <div role="status" aria-label="Loading">
          <Skeleton className="h-64" />
        </div>
      ) : availability.isError || !availability.data.open ? (
        <Alert tone="warning" title={availability.isError ? 'The page could not be loaded' : 'Registration is not open yet'}>
          {availability.isError ? errorMessage(availability.error) : 'New clinics cannot be registered online at the moment.'}
        </Alert>
      ) : (
        <Card>
          <CardContent className="py-6">
            {setupToken ? (
              <ClinicForm
                setupToken={setupToken}
                onStartAgain={forget}
                onCreated={(session) => {
                  window.sessionStorage.removeItem(SETUP_KEY)
                  startSession(session)
                  void navigate('/', { replace: true })
                }}
              />
            ) : pending ? (
              <CodeForm
                {...pending}
                onBack={() => setPending(null)}
                onVerified={(token) => {
                  window.sessionStorage.setItem(SETUP_KEY, token)
                  setSetupToken(token)
                }}
              />
            ) : (
              <DoctorForm onStarted={setPending} />
            )}
          </CardContent>
        </Card>
      )}
      <p className="mt-5 text-center text-sm text-muted-foreground">
        Already registered?{' '}
        <Link to="/login" className="font-medium text-primary hover:underline">
          Sign in
        </Link>
      </p>
    </PublicShell>
  )
}

interface TextProps {
  label: string
  value: string
  onChange: (value: string) => void
  error?: string
  hint?: string
  type?: HTMLInputTypeAttribute
  inputMode?: 'numeric' | 'decimal'
  autoComplete?: string
  maxLength?: number
}

function Text({ label, value, onChange, error, hint, ...input }: TextProps) {
  return (
    <Field label={label} required error={error} hint={hint}>
      {(props) => <Input {...props} {...input} value={value} onChange={(event) => onChange(event.target.value)} />}
    </Field>
  )
}

function Submit({ busy, children }: { busy: boolean; children: string }) {
  return (
    <Button type="submit" size="lg" className="w-full" disabled={busy}>
      {busy && <Loader2 className="animate-spin" aria-hidden="true" />}
      {children}
    </Button>
  )
}

function DoctorForm({ onStarted }: { onStarted: (pending: { signupId: string; email: string }) => void }) {
  const [form, setForm] = useState({
    fullName: '', email: '', phone: '', password: '', confirmPassword: '', leaveBlank: '',
  })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const set = (field: keyof typeof form) => (value: string) => setForm((current) => ({ ...current, [field]: value }))

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setFailure(null)
    const problems: Errors = {}
    if (!form.fullName.trim()) problems.fullName = 'Full name is required'
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) problems.email = 'Enter a valid email address'
    // The server decides whether the unreachable test range is accepted.
    if (!isValidIndianMobile(form.phone, true)) problems.phone = PHONE_PROBLEM
    if (form.password.length < 8) problems.password = 'Password must be at least 8 characters'
    if (form.confirmPassword !== form.password) problems.confirmPassword = 'The passwords do not match'
    setErrors(problems)
    if (Object.keys(problems).length > 0) return

    setBusy(true)
    const email = form.email.trim()
    try {
      const { signupId } = await startSignup({ ...form, fullName: form.fullName.trim(), email, phone: form.phone.trim() })
      onStarted({ signupId, email })
    } catch (error) {
      const read = readFailure(error)
      setErrors(read.errors)
      setFailure(read.failure)
      setBusy(false)
    }
  }

  return (
    <form onSubmit={(event) => void handleSubmit(event)} noValidate className="space-y-4">
      {failure && <Alert title="The registration was not started">{failure}</Alert>}
      <Text label="Doctor's full name" value={form.fullName} onChange={set('fullName')} error={errors.fullName} autoComplete="name" maxLength={120} />
      <Text label="Email" type="email" value={form.email} onChange={set('email')} error={errors.email} hint="We will send a code to this address." autoComplete="email" maxLength={160} />
      <Text label="Mobile number" type="tel" inputMode="numeric" value={form.phone} onChange={set('phone')} error={errors.phone} hint="You will sign in with this number." autoComplete="tel" />
      <Text label="Password" type="password" value={form.password} onChange={set('password')} error={errors.password} hint="At least 8 characters." autoComplete="new-password" maxLength={72} />
      <Text label="Confirm password" type="password" value={form.confirmPassword} onChange={set('confirmPassword')} error={errors.confirmPassword} autoComplete="new-password" maxLength={72} />
      <div className="hidden" aria-hidden="true">
        <input
          name="website"
          tabIndex={-1}
          autoComplete="off"
          value={form.leaveBlank}
          onChange={(event) => set('leaveBlank')(event.target.value)}
        />
      </div>
      <Submit busy={busy}>Continue</Submit>
    </form>
  )
}

function CodeForm({ signupId, email, onBack, onVerified }: {
  signupId: string
  email: string
  onBack: () => void
  onVerified: (setupToken: string) => void
}) {
  const [code, setCode] = useState('')
  const [error, setError] = useState<string | undefined>()
  const [failure, setFailure] = useState<string | null>(null)
  const [resent, setResent] = useState(false)
  const [busy, setBusy] = useState(false)

  async function run(work: () => Promise<void>) {
    setBusy(true)
    setError(undefined)
    setFailure(null)
    setResent(false)
    try {
      await work()
    } catch (caught) {
      const read = readFailure(caught)
      setError(read.errors.code)
      setFailure(read.failure)
    }
    setBusy(false)
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    if (!/^\d{6}$/.test(code.trim())) {
      setError('Enter the 6-digit code')
      return
    }
    void run(async () => onVerified((await verifySignupCode(signupId, code.trim())).setupToken))
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="space-y-4">
      {failure && <Alert title={failure} />}
      <p className="text-sm">
        We sent a 6-digit code to <span className="font-medium">{email}</span>. It is valid for 10 minutes. Check your
        spam folder too.
      </p>
      <Text label="Verification code" value={code} onChange={setCode} error={error} inputMode="numeric" autoComplete="one-time-code" maxLength={6} />
      <Submit busy={busy}>Verify email</Submit>
      {resent && (
        <p role="status" className="text-sm text-success">
          A new code was sent.
        </p>
      )}
      <div className="flex justify-between">
        <Button variant="ghost" size="sm" disabled={busy} onClick={onBack}>
          Change details
        </Button>
        <Button
          variant="ghost"
          size="sm"
          disabled={busy}
          onClick={() =>
            void run(async () => {
              await resendSignupCode(signupId)
              setResent(true)
            })
          }
        >
          Send a new code
        </Button>
      </div>
    </form>
  )
}

function ClinicForm({ setupToken, onCreated, onStartAgain }: {
  setupToken: string
  onCreated: (session: Awaited<ReturnType<typeof createClinic>>) => void
  onStartAgain: () => void
}) {
  const [form, setForm] = useState({
    name: '', speciality: '', address: '', city: '', state: '', pincode: '', phone: '', consultationFee: '',
  })
  const [days, setDays] = useState([1, 2, 3, 4, 5, 6])
  const [hours, setHours] = useState({ start: '', end: '', secondStart: '', secondEnd: '' })
  const [slotMinutes, setSlotMinutes] = useState(15)
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState<string | null>(null)
  const [expired, setExpired] = useState(false)
  const [busy, setBusy] = useState(false)
  const set = (field: keyof typeof form) => (value: string) => setForm((current) => ({ ...current, [field]: value }))

  const hasSecond = hours.secondStart !== '' || hours.secondEnd !== ''
  const sessions = days.flatMap((weekday) => [
    { weekday, startTime: hours.start, endTime: hours.end, slotMinutes },
    ...(hasSecond ? [{ weekday, startTime: hours.secondStart, endTime: hours.secondEnd, slotMinutes }] : []),
  ])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setFailure(null)
    const problems: Errors = {}
    if (!form.name.trim()) problems.name = 'Clinic name is required'
    if (!form.speciality.trim()) problems.speciality = 'Speciality is required'
    if (!form.address.trim()) problems.address = 'Address is required'
    if (!form.city.trim()) problems.city = 'City is required'
    if (!form.state.trim()) problems.state = 'State is required'
    if (!/^[1-9]\d{5}$/.test(form.pincode.trim())) problems.pincode = 'PIN code must be 6 digits'
    if (!isValidIndianMobile(form.phone, true)) problems.phone = PHONE_PROBLEM
    if (!/^\d{1,6}(\.\d{1,2})?$/.test(form.consultationFee.trim())) problems.consultationFee = 'Enter the fee in rupees, e.g. 500'
    const hoursProblem = days.length === 0 ? 'Choose at least one working day' : validateSessions(sessions)
    if (hoursProblem) problems.sessions = hoursProblem
    setErrors(problems)
    if (Object.keys(problems).length > 0) return

    setBusy(true)
    try {
      onCreated(await createClinic(setupToken, { ...form, consultationFee: form.consultationFee.trim(), sessions }))
    } catch (error) {
      const read = readFailure(error)
      const hoursError = Object.entries(read.errors).find(([field]) => field.startsWith('sessions'))
      setErrors(hoursError ? { ...read.errors, sessions: hoursError[1] } : read.errors)
      setFailure(read.failure)
      setExpired(error instanceof ApiError && error.status === 409)
      setBusy(false)
    }
  }

  const time = (label: string, field: keyof typeof hours) => (
    <Field label={label}>
      {(props) => (
        <Input
          {...props}
          type="time"
          value={hours[field]}
          onChange={(event) => setHours((current) => ({ ...current, [field]: event.target.value }))}
        />
      )}
    </Field>
  )

  return (
    <form onSubmit={(event) => void handleSubmit(event)} noValidate className="space-y-4">
      {failure && (
        <Alert title="The clinic was not created">
          {failure}
          {expired && (
            <Button variant="outline" size="sm" className="mt-2" onClick={onStartAgain}>
              Start again
            </Button>
          )}
        </Alert>
      )}
      <Text label="Clinic name" value={form.name} onChange={set('name')} error={errors.name} maxLength={120} />
      <Text label="Clinic speciality" value={form.speciality} onChange={set('speciality')} error={errors.speciality} hint="For example General Medicine or Dental." maxLength={120} />
      <Text label="Clinic address" value={form.address} onChange={set('address')} error={errors.address} autoComplete="street-address" maxLength={200} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Text label="City" value={form.city} onChange={set('city')} error={errors.city} maxLength={80} />
        <Text label="State" value={form.state} onChange={set('state')} error={errors.state} maxLength={80} />
        <Text label="PIN code" value={form.pincode} onChange={set('pincode')} error={errors.pincode} inputMode="numeric" maxLength={6} />
        <Text label="Consultation fee (₹)" value={form.consultationFee} onChange={set('consultationFee')} error={errors.consultationFee} inputMode="decimal" />
      </div>
      <Text label="Clinic mobile number" type="tel" inputMode="numeric" value={form.phone} onChange={set('phone')} error={errors.phone} />

      <fieldset className="space-y-3">
        <legend className="text-sm font-medium">Clinic working hours</legend>
        <div className="flex flex-wrap gap-x-4 gap-y-2">
          {WEEKDAY_NAMES.map((name, index) => (
            <label key={name} className="flex items-center gap-2 text-sm">
              <input
                type="checkbox"
                checked={days.includes(index + 1)}
                onChange={(event) =>
                  setDays((current) =>
                    event.target.checked ? [...current, index + 1].sort() : current.filter((day) => day !== index + 1),
                  )
                }
              />
              {name}
            </label>
          ))}
        </div>
        <div className="grid grid-cols-2 gap-3">
          {time('Opens', 'start')}
          {time('Closes', 'end')}
          {time('Reopens (optional)', 'secondStart')}
          {time('Closes again (optional)', 'secondEnd')}
        </div>
        <Field label="Time for each appointment" hint="You can set different hours for each day later, in Working hours.">
          {(props) => (
            <Select {...props} value={slotMinutes} onChange={(event) => setSlotMinutes(Number(event.target.value))}>
              {SLOT_LENGTHS.map((minutes) => (
                <option key={minutes} value={minutes}>
                  {minutes} minutes
                </option>
              ))}
            </Select>
          )}
        </Field>
        {errors.sessions && (
          <p role="alert" className="text-sm text-destructive">
            {errors.sessions}
          </p>
        )}
      </fieldset>
      <Submit busy={busy}>Create clinic</Submit>
    </form>
  )
}
