import { Eye, EyeOff, Loader2, Play } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'

import { FEATURES } from '@/components/site/features'
import { SiteHero } from '@/components/site/SiteHero'
import { ProductPreview } from '@/components/site/ProductPreview'
import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { useAuth } from '@/hooks/useAuth'
import { DEMO_LENGTH } from '@/lib/demo'
import { TONES } from '@/lib/tones'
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
    <main className="flex-1">
      {/* The cards overlap the end of the dark opening. */}
      <div className="bg-linear-to-b from-brand-deep from-40% to-card to-40% lg:from-60% lg:to-60%">
        <SiteHero
          title={
            <>
              Your clinic’s whole day, <em>on one screen</em>.
            </>
          }
          text="Appointments, queue, prescriptions, billing and follow-ups for doctors and reception."
        >
          <Link
            to="/demo"
            className="mt-6 inline-flex h-12 items-center gap-2.5 rounded-md bg-white px-6 font-semibold text-brand-deep transition-colors hover:bg-[#c9f0e8] focus-visible:outline-white"
          >
            <Play className="size-5 fill-current" aria-hidden="true" />
            Watch the demo
            <span className="font-normal">({DEMO_LENGTH})</span>
          </Link>
        </SiteHero>
        <div className="mx-auto max-w-6xl px-4 pb-8 sm:px-8">
          {/* The sign-in card comes first on phones, and sits on the right on large screens. */}
          <div className="grid gap-8 lg:grid-cols-[1fr_24rem]">
            <section
              aria-labelledby="sign-in-heading"
              className="mx-auto w-full max-w-md self-start rounded-2xl border border-border bg-card p-6 shadow-xl sm:p-7 lg:order-last"
            >
              <h2 id="sign-in-heading" className="text-2xl font-semibold tracking-tight">
                Sign in to your clinic
              </h2>
              <form onSubmit={handleSubmit} noValidate className="mt-6 space-y-5">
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
                  <div className="mb-1.5 flex items-baseline justify-between text-sm">
                    <label htmlFor="login-password" className="font-medium">
                      Password
                    </label>
                    <Link to="/forgot-password" className="font-medium text-primary hover:underline">
                      Forgot password?
                    </Link>
                  </div>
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

              <p className="mt-6 border-t border-border pt-5 text-sm text-muted-foreground">
                New to Clinisutra?{' '}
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
            </section>
            <ProductPreview />
          </div>
        </div>
      </div>

      <VisitTimeline />
      <FeatureLinks />
    </main>
  )
}

const VISIT = [
  { time: '10:02', title: 'Booked online', text: 'The patient scans your clinic’s QR code and picks a free time.' },
  { time: '10:31', title: 'Checked in', text: 'Reception marks them as arrived and they get a token.' },
  { time: '10:38', title: 'Prescription signed', text: 'The doctor types, signs and prints a clean A4 page.' },
  { time: '10:42', title: 'Follow-up set', text: 'The date is saved, so reception knows who is due back.' },
]

/** One visit from booking to follow-up. */
function VisitTimeline() {
  return (
    <section className="mx-auto max-w-6xl px-4 py-16 sm:px-8 sm:py-20">
      <h2 className="text-3xl font-bold tracking-tight text-balance sm:text-4xl">
        One visit, <em className="font-serif font-normal text-primary">start to finish</em>
      </h2>
      <ol className="mt-10 grid sm:grid-cols-2 sm:gap-y-10 lg:grid-cols-4">
        {VISIT.map(({ time, title, text }) => (
          <li
            key={title}
            className="relative border-l-2 border-primary/30 pb-8 pl-6 last:pb-0 sm:border-l-0 sm:border-t-2 sm:pb-0 sm:pl-0 sm:pr-8 sm:pt-6"
          >
            <span
              aria-hidden="true"
              className="absolute -left-2 top-1 size-3.5 rounded-full border-[3px] border-primary bg-card sm:-top-2 sm:left-0"
            />
            <p className="text-sm font-medium tabular-nums text-primary">{time}</p>
            <h3 className="mt-1 text-lg font-semibold">{title}</h3>
            <p className="mt-1 leading-relaxed text-muted-foreground">{text}</p>
          </li>
        ))}
      </ol>
      <p className="mt-8 text-sm text-muted-foreground">An example visit. The times are only an illustration.</p>
    </section>
  )
}

function FeatureLinks() {
  return (
    <section className="bg-primary-soft">
      <div className="mx-auto max-w-6xl px-4 py-16 sm:px-8 sm:py-20">
        <h2 className="text-3xl font-bold tracking-tight text-balance sm:text-4xl">
          What your team <em className="font-serif font-normal text-primary">gets</em>
        </h2>
        <ul className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {FEATURES.map(({ id, icon: Icon, tone, title, short }) => (
            <li key={id}>
              <Link to={`/features#${id}`} className="group flex h-full gap-3 rounded-xl bg-card p-4 shadow-sm transition-shadow hover:shadow-md">
                <span aria-hidden="true" className={cn('flex size-11 shrink-0 items-center justify-center rounded-xl', TONES[tone].solid)}>
                  <Icon className="size-5" />
                </span>
                <span>
                  <span className="block font-semibold group-hover:underline">{title}</span>
                  <span className="mt-0.5 block text-sm text-muted-foreground">{short}</span>
                </span>
              </Link>
            </li>
          ))}
        </ul>
      </div>
    </section>
  )
}
