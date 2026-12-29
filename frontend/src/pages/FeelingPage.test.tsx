import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { TreatmentCheckPanel } from '@/components/recalls/TreatmentCheckPanel'
import { FeelingPage } from '@/pages/FeelingPage'
import { ApiError } from '@/services/http'
import {
  getFeelingPage,
  getTreatmentChecks,
  markTreatmentCheckHandled,
  sendFeeling,
  switchTreatmentChecks,
  type FeelingPageInfo,
  type TreatmentCheckDesk,
} from '@/services/treatmentChecks'
import { renderPage } from '@/test/render'

const auth = vi.hoisted(() => ({ user: null as unknown }))

vi.mock('@/hooks/useAuth', () => ({ useAuth: () => ({ user: auth.user }) }))
vi.mock('@/services/treatmentChecks', () => ({
  getFeelingPage: vi.fn(),
  sendFeeling: vi.fn(),
  getTreatmentChecks: vi.fn(),
  markTreatmentCheckHandled: vi.fn(),
  switchTreatmentChecks: vi.fn(),
}))

const page: FeelingPageInfo = {
  clinicName: 'Synthetic Clinic A',
  clinicPhone: '+910000000100',
  answer: null,
  open: true,
  bookingToken: 'synthetic-booking-token',
}
const desk: TreatmentCheckDesk = {
  enabled: true,
  whatsappEnabled: true,
  counts: { asked: 9, better: 6, same: 1, worse: 1 },
  attention: [
    {
      id: 'check-1',
      patientId: 'patient-ravi',
      patientName: 'Ravi Synthetic',
      phone: '+910000000112',
      doctorName: 'Dr. Test Alpha',
      visitDate: '2027-03-10',
      answer: 'WORSE',
      answeredAt: '2027-03-15T05:00:00Z',
    },
  ],
}

beforeEach(() => {
  vi.clearAllMocks()
  auth.user = { role: 'DOCTOR', owner: true }
})

describe('the patient’s page', () => {
  const open = () => renderPage(<FeelingPage />, { route: '/feeling/synthetic-token', path: '/feeling/:token' })

  it('sends one tap and tells a patient who is worse how to reach the clinic', async () => {
    vi.mocked(getFeelingPage).mockResolvedValue(page)
    vi.mocked(sendFeeling).mockResolvedValue({ ...page, answer: 'WORSE', open: false })
    open()

    await userEvent.click(await screen.findByRole('button', { name: 'Worse' }))
    expect(sendFeeling).toHaveBeenCalledWith('synthetic-token', 'WORSE')
    expect(await screen.findByText(/The clinic can see your answer/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Call/ })).toHaveAttribute('href', 'tel:+910000000100')
    expect(screen.getByRole('link', { name: 'Book a visit' })).toHaveAttribute('href', '/book/synthetic-booking-token')
    expect(screen.getByText(/call 112/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Better' })).not.toBeInTheDocument()
  })

  it('says so when the link is not valid', async () => {
    vi.mocked(getFeelingPage).mockRejectedValue(new ApiError(404, 'Not found'))
    open()
    expect(await screen.findByText('This link is not valid')).toBeInTheDocument()
  })
})

describe('the panel for staff', () => {
  it('lists who to call and takes them off once followed up', async () => {
    vi.mocked(getTreatmentChecks).mockResolvedValueOnce(desk).mockResolvedValue({ ...desk, attention: [] })
    vi.mocked(markTreatmentCheckHandled).mockResolvedValue(undefined)
    renderPage(<TreatmentCheckPanel />)

    expect(await screen.findByRole('link', { name: 'Ravi Synthetic' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Followed up: Ravi Synthetic' }))
    expect(vi.mocked(markTreatmentCheckHandled).mock.calls[0][0]).toBe('check-1')
    await waitFor(() => expect(screen.queryByText('Ravi Synthetic')).not.toBeInTheDocument())
  })

  it('lets the owner switch it on, and stays out of the way of other staff', async () => {
    const off = { ...desk, enabled: false, attention: [] }
    vi.mocked(getTreatmentChecks).mockResolvedValue(off)
    vi.mocked(switchTreatmentChecks).mockResolvedValue({ ...desk, attention: [] })
    const { unmount } = renderPage(<TreatmentCheckPanel />)
    await userEvent.click(await screen.findByRole('button', { name: 'Switch on' }))
    expect(vi.mocked(switchTreatmentChecks).mock.calls[0][0]).toBe(true)
    expect(await screen.findByRole('button', { name: 'Switch off' })).toBeInTheDocument()
    unmount()

    auth.user = { role: 'RECEPTIONIST', owner: false }
    renderPage(<TreatmentCheckPanel />)
    await waitFor(() => expect(getTreatmentChecks).toHaveBeenCalledTimes(2))
    expect(screen.queryByText('Did they get better?')).not.toBeInTheDocument()
  })
})
