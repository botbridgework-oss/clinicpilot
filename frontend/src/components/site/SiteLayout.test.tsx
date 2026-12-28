import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

import { App } from '@/App'
import { AuthProvider } from '@/hooks/useAuth'
import { COMPANY } from '@/lib/company'

beforeEach(() => {
  window.sessionStorage.clear()
  // As current Chrome does; the page once crashed on the returned promise.
  vi.stubGlobal('scrollTo', () => Promise.resolve())
  Element.prototype.scrollIntoView = vi.fn()
})
afterEach(() => vi.unstubAllGlobals())

it('lets a signed-out visitor go between sign-in, features and contact', async () => {
  const user = userEvent.setup()
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AuthProvider>
        <MemoryRouter initialEntries={['/login']}>
          <App />
        </MemoryRouter>
      </AuthProvider>
    </QueryClientProvider>,
  )

  const menu = () => within(screen.getByRole('navigation', { name: 'Website' }))
  await user.click(menu().getByRole('button', { name: 'Features' }))
  await user.keyboard('{Escape}')
  expect(menu().queryByRole('link', { name: /Prescriptions/ })).not.toBeInTheDocument()
  await user.click(menu().getByRole('button', { name: 'Features' }))
  await user.click(menu().getByRole('link', { name: /Prescriptions/ }))
  expect(menu().queryByRole('link', { name: /Prescriptions/ })).not.toBeInTheDocument()
  expect(screen.getByRole('heading', { level: 1, name: /whole day/ })).toBeInTheDocument()

  await user.click(menu().getByRole('link', { name: 'Contact' }))
  expect(screen.getByRole('heading', { name: 'Contact us' })).toBeInTheDocument()
  expect(screen.getAllByRole('link', { name: COMPANY.email })[0]).toHaveAttribute(
    'href',
    expect.stringContaining(`mailto:${COMPANY.email}`),
  )

  // The phone menu opens, and closes once a page is chosen.
  await user.click(screen.getByRole('button', { name: 'Open menu' }))
  const phoneMenu = within(screen.getByRole('navigation', { name: 'Website menu' }))
  await user.click(phoneMenu.getByRole('link', { name: 'Sign in' }))
  expect(screen.getByRole('button', { name: 'Sign in' })).toBeInTheDocument()
  expect(screen.queryByRole('navigation', { name: 'Website menu' })).not.toBeInTheDocument()
})
