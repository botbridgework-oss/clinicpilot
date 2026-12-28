import { Eye, EyeOff, Loader2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'

import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { useAuth } from '@/hooks/useAuth'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'

export function LoginPage() {
  const { user, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [phone, setPhone] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  const returnTo = (location.state as { from?: string } | null)?.from ?? '/'

  if (user) return <Navigate to={returnTo} replace />

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    if (!phone.trim() || !password) {
      setError('Enter your mobile number and password.')
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      await login(phone.trim(), password)
      navigate(returnTo, { replace: true })
    } catch (caught) {
      setError(errorMessage(caught))
      setSubmitting(false)
    }
  }

  return (
    // A screen tall below the header, so the footer never squeezes the form.
    <div className="grid min-h-[calc(100dvh-4.5rem)] flex-1 bg-card lg:grid-cols-2">
      <BrandPanel />

      <main className="flex flex-col px-6 py-8 sm:px-10">
        <div className="mx-auto flex w-full max-w-sm flex-1 flex-col justify-center py-10">
          <h1 className="text-3xl font-semibold tracking-tight">Welcome back</h1>
          <p className="mt-2 text-muted-foreground">Sign in to your clinic</p>

          <form onSubmit={handleSubmit} noValidate className="mt-8 space-y-5">
            {error && <Alert title={error} />}
            <div>
              <label htmlFor="login-phone" className="mb-1.5 block text-sm font-medium">
                Mobile number
              </label>
              <Input
                id="login-phone"
                type="tel"
                inputMode="tel"
                autoComplete="username"
                autoFocus
                className="h-12 sm:text-base"
                value={phone}
                onChange={(event) => setPhone(event.target.value)}
              />
            </div>
            <div>
              <label htmlFor="login-password" className="mb-1.5 block text-sm font-medium">
                Password
              </label>
              <div className="relative">
                <Input
                  id="login-password"
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="current-password"
                  className="h-12 pr-12 sm:text-base"
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                />
                <button
                  type="button"
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                  className="absolute inset-y-0 right-0 flex w-12 items-center justify-center rounded-md text-muted-foreground hover:text-foreground"
                  onClick={() => setShowPassword((current) => !current)}
                >
                  {showPassword ? (
                    <EyeOff className="size-5" aria-hidden="true" />
                  ) : (
                    <Eye className="size-5" aria-hidden="true" />
                  )}
                </button>
              </div>
            </div>
            <Button type="submit" size="lg" className="h-12 w-full" disabled={submitting}>
              {submitting && <Loader2 className="animate-spin" aria-hidden="true" />}
              {submitting ? 'Signing in…' : 'Sign in'}
            </Button>
          </form>

          <p className="mt-8 border-t border-border pt-6 text-sm text-muted-foreground">
            New to Vaidyora?{' '}
            <Link to="/register-clinic" className="font-medium text-primary hover:underline">
              Register Your Clinic
            </Link>
          </p>
          <p className="mt-2 text-sm text-muted-foreground">
            Trouble signing in?{' '}
            <Link to="/contact" className="font-medium text-primary hover:underline">
              Contact us
            </Link>
          </p>
        </div>
      </main>
    </div>
  )
}

/** Sample rows for the picture of the queue. Times and tokens only: no people, real or invented. */
const SAMPLE_QUEUE = [
  { token: 7, time: '10:15', status: 'With doctor', current: true },
  { token: 8, time: '10:30', status: 'Waiting', current: false },
  { token: 9, time: '10:45', status: 'Waiting', current: false },
  { token: 10, time: '11:00', status: 'Booked', current: false },
]

/** Large screens only: what the product does, and a small picture of the clinic's queue. */
function BrandPanel() {
  return (
    <aside className="hidden flex-col items-center justify-center bg-[#0a4540] p-12 text-white lg:flex">
      <div className="max-w-md">
        <p className="text-4xl font-semibold leading-tight tracking-tight text-balance">
          Your clinic’s whole day, on one screen.
        </p>
        <p className="mt-4 leading-relaxed text-white/75">
          Appointments, queue, prescriptions, billing and follow-ups for doctors and reception.
        </p>

        <div aria-hidden="true" className="mt-10 rounded-xl bg-white p-2 text-foreground shadow-xl">
          <p className="px-3 pb-2 pt-2 text-sm font-semibold">Today’s queue</p>
          {SAMPLE_QUEUE.map((row) => (
            <div
              key={row.token}
              className={cn(
                'flex items-center gap-4 rounded-lg px-3 py-2.5 text-sm',
                row.current && 'bg-primary-soft font-medium text-primary-hover',
              )}
            >
              <span className="w-16 tabular-nums">Token {row.token}</span>
              <span className="flex-1 tabular-nums">{row.time}</span>
              <span className={row.current ? undefined : 'text-muted-foreground'}>{row.status}</span>
            </div>
          ))}
        </div>

        <p className="mt-8 text-sm text-white/70">Each clinic’s records are visible only to its own staff.</p>
      </div>
    </aside>
  )
}
