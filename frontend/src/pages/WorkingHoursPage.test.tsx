import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { validateSessions, WorkingHoursPage } from '@/pages/WorkingHoursPage'
import { getSchedule, listDoctors, replaceSchedule } from '@/services/appointments'
import type { UserInfo } from '@/services/auth'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO } from '@/test/fixtures'
import { renderPage } from '@/test/render'

const auth = vi.hoisted(() => ({ user: null as unknown }))

vi.mock('@/hooks/useAuth', () => ({
  useAuth: () => ({ user: auth.user, sessionEnd: null, login: vi.fn(), logout: vi.fn() }),
}))

vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  getSchedule: vi.fn(),
  listDoctors: vi.fn(),
  replaceSchedule: vi.fn(),
}))

const getScheduleMock = vi.mocked(getSchedule)
const listDoctorsMock = vi.mocked(listDoctors)
const replaceScheduleMock = vi.mocked(replaceSchedule)

const owner: UserInfo = {
  id: DOCTOR_ALPHA.id,
  fullName: DOCTOR_ALPHA.fullName,
  role: 'DOCTOR',
  owner: true,
  clinicId: 'a0000000-0000-4000-8000-000000000001',
  clinicName: 'Synthetic Clinic A',
}
const secondDoctor: UserInfo = { ...owner, id: DOCTOR_ALPHA_TWO.id, fullName: DOCTOR_ALPHA_TWO.fullName, owner: false }
const receptionist: UserInfo = { ...owner, id: 'reception', fullName: 'Reception Alpha', role: 'RECEPTIONIST', owner: false }

const mondayMorning = { weekday: 1, startTime: '09:00:00', endTime: '13:00:00', slotMinutes: 15 }

function renderHours() {
  return renderPage(<WorkingHoursPage />, { route: '/settings/hours', path: '/settings/hours' })
}

function day(name: string) {
  return screen.getByRole('region', { name })
}

beforeEach(() => {
  auth.user = owner
  getScheduleMock.mockReset()
  listDoctorsMock.mockReset()
  replaceScheduleMock.mockReset()
  listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA, DOCTOR_ALPHA_TWO])
  getScheduleMock.mockResolvedValue([mondayMorning])
})

describe('WorkingHoursPage', () => {
  it("shows the doctor's sessions by day, and closed days", async () => {
    renderHours()

    const monday = await screen.findByRole('region', { name: 'Monday' })
    await waitFor(() => expect(within(monday).getByLabelText('From')).toHaveValue('09:00'))
    expect(within(monday).getByLabelText('To')).toHaveValue('13:00')
    expect(within(monday).getByLabelText('Each appointment')).toHaveValue('15')
    expect(within(day('Sunday')).getByText('Closed')).toBeInTheDocument()
    expect(getScheduleMock).toHaveBeenCalledWith(DOCTOR_ALPHA.id, expect.anything())
  })

  it('adds an evening session and saves the whole week', async () => {
    replaceScheduleMock.mockImplementation(async (_doctorId, sessions) => sessions)
    const user = userEvent.setup()
    renderHours()
    await screen.findByDisplayValue('09:00')

    await user.click(screen.getByRole('button', { name: 'Add session on Monday' }))
    await user.click(screen.getByRole('button', { name: 'Add session on Saturday' }))
    await user.selectOptions(within(day('Saturday')).getByLabelText('Each appointment'), '30')
    await user.click(screen.getByRole('button', { name: 'Save working hours' }))

    await waitFor(() => expect(replaceScheduleMock).toHaveBeenCalledTimes(1))
    expect(replaceScheduleMock.mock.calls[0][0]).toBe(DOCTOR_ALPHA.id)
    expect(replaceScheduleMock.mock.calls[0][1]).toEqual([
      { weekday: 1, startTime: '09:00', endTime: '13:00', slotMinutes: 15 },
      { weekday: 1, startTime: '17:00', endTime: '20:00', slotMinutes: 15 },
      { weekday: 6, startTime: '09:00', endTime: '13:00', slotMinutes: 30 },
    ])
    expect(await screen.findByText('Saved')).toBeInTheDocument()
  })

  it('removes a session, closing the day', async () => {
    replaceScheduleMock.mockResolvedValue([])
    const user = userEvent.setup()
    renderHours()
    await screen.findByDisplayValue('09:00')

    await user.click(screen.getByRole('button', { name: 'Remove Monday session starting 09:00' }))
    expect(within(day('Monday')).getByText('Closed')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Save working hours' }))
    await waitFor(() => expect(replaceScheduleMock).toHaveBeenCalledWith(DOCTOR_ALPHA.id, []))
  })

  it('refuses to save overlapping sessions', async () => {
    getScheduleMock.mockResolvedValue([
      mondayMorning,
      { weekday: 1, startTime: '12:00:00', endTime: '14:00:00', slotMinutes: 15 },
    ])
    const user = userEvent.setup()
    renderHours()
    await screen.findByDisplayValue('12:00')

    await user.click(screen.getByRole('button', { name: 'Save working hours' }))

    expect(screen.getByRole('alert')).toHaveTextContent('Monday: two sessions overlap.')
    expect(replaceScheduleMock).not.toHaveBeenCalled()
  })

  it('loads the other doctor when the owner switches', async () => {
    const user = userEvent.setup()
    renderHours()
    await screen.findByDisplayValue('09:00')

    await user.selectOptions(screen.getByLabelText('Doctor'), DOCTOR_ALPHA_TWO.id)

    await waitFor(() => expect(getScheduleMock).toHaveBeenCalledWith(DOCTOR_ALPHA_TWO.id, expect.anything()))
    expect(await screen.findByRole('button', { name: 'Save working hours' })).toBeInTheDocument()
  })

  it("lets a doctor edit their own hours but only view a colleague's", async () => {
    auth.user = secondDoctor
    const user = userEvent.setup()
    renderHours()

    // Opens on the signed-in doctor.
    await waitFor(() => expect(screen.getByLabelText('Doctor')).toHaveValue(DOCTOR_ALPHA_TWO.id))
    expect(await screen.findByRole('button', { name: 'Save working hours' })).toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('Doctor'), DOCTOR_ALPHA.id)

    expect(await screen.findByText('View only')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save working hours' })).not.toBeInTheDocument()
    await waitFor(() => expect(within(day('Monday')).getByLabelText('From')).toBeDisabled())
  })

  it('is view-only for a receptionist', async () => {
    auth.user = receptionist
    renderHours()

    expect(await screen.findByText('View only')).toBeInTheDocument()
    await waitFor(() => expect(within(day('Monday')).getByLabelText('From')).toBeDisabled())
    expect(screen.queryByRole('button', { name: /Add session/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save working hours' })).not.toBeInTheDocument()
  })
})

describe('validateSessions', () => {
  const session = (weekday: number, startTime: string, endTime: string) => ({
    weekday,
    startTime,
    endTime,
    slotMinutes: 15,
  })

  it('accepts separate and back-to-back sessions', () => {
    expect(validateSessions([session(1, '09:00', '13:00'), session(1, '13:00', '15:00'), session(2, '10:00', '12:00')])).toBeNull()
    expect(validateSessions([])).toBeNull()
  })

  it('rejects a session that ends before it starts', () => {
    expect(validateSessions([session(3, '13:00', '09:00')])).toBe('Wednesday: the end time must be after the start time.')
  })

  it('rejects a missing time', () => {
    expect(validateSessions([session(5, '', '12:00')])).toBe('Friday: enter a start and an end time.')
  })

  it('rejects overlapping sessions on the same day only', () => {
    expect(validateSessions([session(1, '09:00', '12:00'), session(1, '11:00', '13:00')])).toBe('Monday: two sessions overlap.')
    expect(validateSessions([session(1, '09:00', '12:00'), session(2, '11:00', '13:00')])).toBeNull()
  })
})
