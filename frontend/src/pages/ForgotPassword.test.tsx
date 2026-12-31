import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { App } from '@/App'
import { PublicShell } from '@/components/booking/PublicShell'
import { WhatsAppButton } from '@/components/site/SiteLayout'
import { AuthProvider } from '@/hooks/useAuth'
import { ApiError } from '@/services/http'
import { completePasswordReset, requestPasswordReset } from '@/services/passwordReset'

vi.mock('@/services/passwordReset', () => ({ completePasswordReset: vi.fn(), requestPasswordReset: vi.fn() }))
const ask = vi.mocked(requestPasswordReset)
const complete = vi.mocked(completePasswordReset)

function open(path: string) {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AuthProvider>
        <MemoryRouter initialEntries={[path]}>
          <App />
        </MemoryRouter>
      </AuthProvider>
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  window.sessionStorage.clear()
  vi.stubGlobal('scrollTo', () => undefined)
  ask.mockReset().mockResolvedValue({ resetId: 'reset-1' })
  complete.mockReset().mockResolvedValue(undefined)
})
afterEach(() => vi.unstubAllGlobals())

describe('forgot password', () => {
  it('goes from the sign-in page to a new password', async () => {
    const user = userEvent.setup()
    open('/login')
    await user.click(screen.getByRole('link', { name: 'Forgot password?' }))
    await user.type(screen.getByLabelText(/Mobile number/), '0000000901')
    await user.click(screen.getByRole('button', { name: 'Send me a code' }))

    await user.type(await screen.findByLabelText(/Code from the email/), '123456')
    await user.type(screen.getByLabelText(/New password/), 'Synthetic-New-1')
    await user.type(screen.getByLabelText(/Type it again/), 'Synthetic-New-2')
    await user.click(screen.getByRole('button', { name: 'Save new password' }))
    expect(screen.getByText('The passwords do not match')).toBeInTheDocument()
    expect(complete).not.toHaveBeenCalled()

    await user.clear(screen.getByLabelText(/Type it again/))
    await user.type(screen.getByLabelText(/Type it again/), 'Synthetic-New-1')
    await user.click(screen.getByRole('button', { name: 'Save new password' }))
    expect(await screen.findByText('Your password is changed')).toBeInTheDocument()
    expect(ask).toHaveBeenCalledWith('0000000901')
    expect(complete).toHaveBeenCalledWith('reset-1', '123456', 'Synthetic-New-1')
  })

  it('shows a wrong code under the field and says when email is not available', async () => {
    const user = userEvent.setup()
    ask.mockRejectedValueOnce(new ApiError(503, 'Passwords cannot be reset by email at the moment.'))
    complete.mockRejectedValue(new ApiError(400, 'Invalid', { fieldErrors: [{ field: 'code', message: 'This code is not correct or has expired' }] }))
    open('/forgot-password')
    await user.type(screen.getByLabelText(/Mobile number/), '0000000901')
    await user.click(screen.getByRole('button', { name: 'Send me a code' }))
    expect(await screen.findByText('Passwords cannot be reset by email at the moment.')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Send me a code' }))
    await user.type(await screen.findByLabelText(/Code from the email/), '000000')
    await user.type(screen.getByLabelText(/New password/), 'Synthetic-New-1')
    await user.type(screen.getByLabelText(/Type it again/), 'Synthetic-New-1')
    await user.click(screen.getByRole('button', { name: 'Save new password' }))
    await waitFor(() => expect(screen.getByLabelText(/Code from the email/)).toHaveAccessibleDescription(/not correct or has expired/))
  })
})

it('names Clinisutra on patient pages, opening a new tab', () => {
  render(<MemoryRouter><PublicShell title="Synthetic Clinic">Form</PublicShell></MemoryRouter>)
  const link = screen.getByRole('link', { name: 'Clinisutra' })
  expect(link).toHaveAttribute('href', '/features')
  expect(link).toHaveAttribute('target', '_blank')
})

it('shows the WhatsApp button only when there is a number', () => {
  const { rerender } = render(<WhatsAppButton />)
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
  rerender(<WhatsAppButton number="+91 00000 00901" />)
  expect(screen.getByRole('link', { name: 'Chat on WhatsApp' }).getAttribute('href')).toMatch(/^https:\/\/wa\.me\/910000000901\?text=/)
})
