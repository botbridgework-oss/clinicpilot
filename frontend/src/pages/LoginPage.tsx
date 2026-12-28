import { Loader2, Stethoscope } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router'

import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { useAuth } from '@/hooks/useAuth'
import { errorMessage } from '@/services/http'

export function LoginPage() {
  const { user, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [phone, setPhone] = useState('')
  const [password, setPassword] = useState('')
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
    <div className="flex min-h-dvh items-center justify-center px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-6 flex flex-col items-center text-center">
          <span className="flex size-12 items-center justify-center rounded-xl bg-primary text-primary-foreground">
            <Stethoscope className="size-7" aria-hidden="true" />
          </span>
          <h1 className="mt-4 text-2xl font-semibold">ClinicPilot</h1>
          <p className="mt-1 text-sm text-muted-foreground">Sign in to your clinic</p>
        </div>

        <Card>
          <CardContent className="py-6">
            <form onSubmit={handleSubmit} noValidate className="space-y-4">
              {error && <Alert title={error} />}
              <div>
                <label htmlFor="login-phone" className="mb-1.5 block text-sm font-medium">
                  Mobile number
                </label>
                <Input
                  id="login-phone"
                  type="tel"
                  inputMode="numeric"
                  autoComplete="username"
                  autoFocus
                  value={phone}
                  onChange={(event) => setPhone(event.target.value)}
                />
              </div>
              <div>
                <label htmlFor="login-password" className="mb-1.5 block text-sm font-medium">
                  Password
                </label>
                <Input
                  id="login-password"
                  type="password"
                  autoComplete="current-password"
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                />
              </div>
              <Button type="submit" size="lg" className="w-full" disabled={submitting}>
                {submitting && <Loader2 className="animate-spin" aria-hidden="true" />}
                {submitting ? 'Signing in…' : 'Sign in'}
              </Button>
            </form>
          </CardContent>
        </Card>
      </div>
    </div>
  )
}
