import { CheckCircle2, Loader2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link } from 'react-router'

import { PublicShell } from '@/components/booking/PublicShell'
import { Alert } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { isValidIndianMobile } from '@/lib/phone'
import { cn } from '@/lib/utils'
import { ApiError, errorMessage } from '@/services/http'
import { completePasswordReset, requestPasswordReset } from '@/services/passwordReset'

type Step = 'phone' | 'code' | 'done'

/** /forgot-password: a code goes to the email address on the account, and sets a new password. */
export function ForgotPasswordPage() {
  const [step, setStep] = useState<Step>('phone')
  const [phone, setPhone] = useState('')
  const [resetId, setResetId] = useState('')
  const [code, setCode] = useState('')
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [failure, setFailure] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function run(work: () => Promise<void>) {
    setBusy(true)
    setErrors({})
    setFailure(null)
    try {
      await work()
    } catch (error) {
      if (error instanceof ApiError && error.fieldErrors.length > 0) {
        setErrors(Object.fromEntries(error.fieldErrors.map((problem) => [problem.field, problem.message])))
      } else {
        setFailure(errorMessage(error))
      }
    }
    setBusy(false)
  }

  function sendCode(event: FormEvent) {
    event.preventDefault()
    // The server decides whether the unreachable test range is accepted.
    if (!isValidIndianMobile(phone, true)) {
      setErrors({ phone: 'Enter a valid 10-digit Indian mobile number' })
      return
    }
    void run(async () => {
      setResetId((await requestPasswordReset(phone.trim())).resetId)
      setCode('')
      setStep('code')
      window.scrollTo?.(0, 0)
    })
  }

  function savePassword(event: FormEvent) {
    event.preventDefault()
    const problems: Record<string, string> = {}
    if (!/^\d{6}$/.test(code.trim())) problems.code = 'Enter the 6-digit code'
    if (password.length < 8) problems.password = 'Password must be at least 8 characters'
    if (confirm !== password) problems.confirm = 'The passwords do not match'
    if (Object.keys(problems).length > 0) {
      setErrors(problems)
      return
    }
    void run(async () => {
      await completePasswordReset(resetId, code.trim(), password)
      setStep('done')
      window.scrollTo?.(0, 0)
    })
  }

  return (
    <PublicShell title="Forgot your password?" subtitle="Set a new one with a code sent to your email" poweredBy={false}>
      <Card>
        <CardContent className="py-6">
          {step === 'phone' && (
            <form onSubmit={sendCode} noValidate className="space-y-4">
              {failure && <Alert title={failure} />}
              <Field label="Mobile number" required error={errors.phone} hint="The number you sign in with.">
                {(props) => (
                  <Input {...props} type="tel" inputMode="tel" autoComplete="username" value={phone} onChange={(event) => setPhone(event.target.value)} />
                )}
              </Field>
              <Submit busy={busy}>Send me a code</Submit>
              <p className="text-sm text-muted-foreground">
                Reception or other staff? Ask your clinic owner: they can set a new password for you in Settings, Staff.
              </p>
            </form>
          )}

          {step === 'code' && (
            <form onSubmit={savePassword} noValidate className="space-y-4">
              {failure && <Alert title={failure} />}
              <p className="text-sm">
                If <span className="font-medium">{phone.trim()}</span> has a login with an email address, we have sent a 6-digit
                code to that address. It is valid for 10 minutes. Check your spam folder too.
              </p>
              <Field label="Code from the email" required error={errors.code}>
                {(props) => (
                  <Input {...props} inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={code} onChange={(event) => setCode(event.target.value)} />
                )}
              </Field>
              <Field label="New password" required error={errors.password} hint="At least 8 characters.">
                {(props) => (
                  <Input {...props} type="password" autoComplete="new-password" maxLength={72} value={password} onChange={(event) => setPassword(event.target.value)} />
                )}
              </Field>
              <Field label="Type it again" required error={errors.confirm}>
                {(props) => (
                  <Input {...props} type="password" autoComplete="new-password" maxLength={72} value={confirm} onChange={(event) => setConfirm(event.target.value)} />
                )}
              </Field>
              <Submit busy={busy}>Save new password</Submit>
              <Button
                variant="ghost"
                size="sm"
                disabled={busy}
                onClick={() => {
                  setErrors({})
                  setFailure(null)
                  setStep('phone')
                }}
              >
                No code? Try again
              </Button>
            </form>
          )}

          {step === 'done' && (
            <div className="text-center">
              <CheckCircle2 className="mx-auto size-12 text-success" aria-hidden="true" />
              <h2 className="mt-3 text-xl font-semibold">Your password is changed</h2>
              <p className="mt-1 text-muted-foreground">Sign in with your mobile number and the new password.</p>
              <Link to="/login" className={cn(buttonVariants({ size: 'lg' }), 'mt-5 w-full')}>
                Sign in
              </Link>
            </div>
          )}
        </CardContent>
      </Card>
      {step !== 'done' && (
        <p className="mt-5 text-center text-sm text-muted-foreground">
          <Link to="/login" className="font-medium text-primary hover:underline">
            Back to sign in
          </Link>{' '}
          or{' '}
          <Link to="/contact" className="font-medium text-primary hover:underline">
            contact us
          </Link>
        </p>
      )}
    </PublicShell>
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
