import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

import { App } from '@/App'
import { AuthProvider } from '@/hooks/useAuth'
import { DEMO_SECTIONS, DEMO_VIDEO } from '@/lib/demo'

beforeEach(() => {
  window.sessionStorage.clear()
  vi.stubGlobal('scrollTo', () => undefined)
  Element.prototype.scrollIntoView = vi.fn()
})
afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

it('opens the demo from the start page and plays it from a chosen step', async () => {
  const play = vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue()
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

  await user.click(screen.getByRole('link', { name: /Watch the demo/ }))
  const video = screen.getByLabelText<HTMLVideoElement>('Clinisutra demo video')
  expect(video.querySelector('source')).toHaveAttribute('src', DEMO_VIDEO.src)
  expect(play).not.toHaveBeenCalled()

  const step = DEMO_SECTIONS[3].steps[0]
  await user.click(screen.getByRole('button', { name: new RegExp(step.title) }))
  expect(video.currentTime).toBe(step.at)
  expect(play).toHaveBeenCalledOnce()
})
