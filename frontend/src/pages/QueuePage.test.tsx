import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { availableActions } from '@/components/appointments/AppointmentCard'
import { addDays } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { QueuePage } from '@/pages/QueuePage'
import { changeAppointmentStatus, listAppointments, listDoctors } from '@/services/appointments'
import type { UserInfo } from '@/services/auth'
import { getFollowUp, saveFollowUp, type FollowUp } from '@/services/followUps'
import { ApiError } from '@/services/http'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO, makeAppointment, patientRef } from '@/test/fixtures'
import { renderPage } from '@/test/render'

const auth = vi.hoisted(() => ({ user: null as unknown }))

vi.mock('@/hooks/useAuth', () => ({
  useAuth: () => ({ user: auth.user, sessionEnd: null, login: vi.fn(), logout: vi.fn() }),
}))

vi.mock('@/services/followUps', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/followUps')>()),
  getFollowUp: vi.fn(),
  saveFollowUp: vi.fn(),
}))

vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  listAppointments: vi.fn(),
  listDoctors: vi.fn(),
  changeAppointmentStatus: vi.fn(),
}))

const listAppointmentsMock = vi.mocked(listAppointments)
const listDoctorsMock = vi.mocked(listDoctors)
const changeStatusMock = vi.mocked(changeAppointmentStatus)
const getFollowUpMock = vi.mocked(getFollowUp)
const saveFollowUpMock = vi.mocked(saveFollowUp)

const today = todayIsoDate()

const receptionist: UserInfo = {
  id: 'a0000000-0001-4000-8000-000000000002',
  fullName: 'Reception Alpha',
  role: 'RECEPTIONIST',
  owner: false,
  clinicId: 'a0000000-0000-4000-8000-000000000001',
  clinicName: 'Synthetic Clinic A',
}
const doctor: UserInfo = { ...receptionist, id: DOCTOR_ALPHA.id, fullName: DOCTOR_ALPHA.fullName, role: 'DOCTOR' }

function todays() {
  return {
    withDoctor: makeAppointment({
      appointmentDate: today,
      status: 'IN_CONSULTATION',
      tokenNumber: 1,
      patient: patientRef('Ravi Synthetic', 'P-000002', '+910000000112'),
    }),
    waitingThird: makeAppointment({
      appointmentDate: today,
      status: 'CHECKED_IN',
      tokenNumber: 3,
      slotTime: null,
      type: 'WALK_IN',
      patient: patientRef('Meena Synthetic', 'P-000003', '+910000000113'),
    }),
    waitingSecond: makeAppointment({
      appointmentDate: today,
      status: 'CHECKED_IN',
      tokenNumber: 2,
      patient: patientRef('Imran Synthetic', 'P-000004', '+910000000114'),
    }),
    booked: makeAppointment({ appointmentDate: today, status: 'BOOKED', slotTime: '11:30:00' }),
    done: makeAppointment({
      appointmentDate: today,
      status: 'COMPLETED',
      tokenNumber: 4,
      patient: patientRef('Lata Synthetic', 'P-000005', '+910000000115'),
    }),
  }
}

function renderQueue() {
  return renderPage(<QueuePage />, { route: '/queue', path: '/queue' })
}

function section(name: string) {
  return screen.getByRole('region', { name })
}

beforeEach(() => {
  auth.user = receptionist
  listAppointmentsMock.mockReset()
  listDoctorsMock.mockReset()
  changeStatusMock.mockReset()
  listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA, DOCTOR_ALPHA_TWO])
})

describe('QueuePage', () => {
  it("asks for today's appointments for all doctors", async () => {
    listAppointmentsMock.mockResolvedValue(Object.values(todays()))

    renderQueue()

    await screen.findByRole('region', { name: 'Waiting' })
    expect(listAppointmentsMock).toHaveBeenCalledWith({ from: today, to: today, doctorId: undefined }, expect.anything())
  })

  it('groups patients by where they are, with the waiting list in token order', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue(Object.values(data))

    renderQueue()

    await screen.findByRole('region', { name: 'Waiting' })
    expect(within(section('In consultation')).getByText('Ravi Synthetic')).toBeInTheDocument()
    expect(within(section('Yet to arrive')).getByText('Asha Synthetic')).toBeInTheDocument()
    expect(within(section('Finished')).getByText('Lata Synthetic')).toBeInTheDocument()

    // Token 2 before token 3, although the API returned them the other way round.
    const waiting = within(section('Waiting')).getAllByRole('listitem')
    expect(waiting).toHaveLength(2)
    expect(within(waiting[0]).getByText('Imran Synthetic')).toBeInTheDocument()
    expect(within(waiting[0]).getByLabelText('Token 2')).toBeInTheDocument()
    expect(within(waiting[1]).getByText('Meena Synthetic')).toBeInTheDocument()
    expect(within(waiting[1]).getByText('Walk-in')).toBeInTheDocument()
  })

  it('shows the counts for each stage', async () => {
    listAppointmentsMock.mockResolvedValue(Object.values(todays()))

    renderQueue()

    await screen.findByRole('region', { name: 'Waiting' })
    const counts = Object.fromEntries(
      screen.getAllByRole('term').map((term) => [term.textContent, term.nextElementSibling?.textContent]),
    )
    expect(counts).toEqual({ 'In consultation': '1', Waiting: '2', 'Yet to arrive': '1', Finished: '1' })
  })

  it('checks a patient in and refreshes the queue', async () => {
    const data = todays()
    const checkedIn = { ...data.booked, status: 'CHECKED_IN' as const, tokenNumber: 5 }
    listAppointmentsMock.mockResolvedValueOnce([data.booked]).mockResolvedValue([checkedIn])
    changeStatusMock.mockResolvedValue(checkedIn)
    const user = userEvent.setup()

    renderQueue()

    await user.click(await screen.findByRole('button', { name: 'Check in: Asha Synthetic' }))

    await waitFor(() => expect(changeStatusMock).toHaveBeenCalledWith(data.booked.id, 'check-in', undefined))
    expect(await within(section('Waiting')).findByLabelText('Token 5')).toBeInTheDocument()
    expect(within(section('Yet to arrive')).getByText('Everyone booked for today has arrived.')).toBeInTheDocument()
  })

  it('moves a waiting patient into consultation and then completes the visit', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue([data.waitingSecond])
    changeStatusMock.mockResolvedValue(data.waitingSecond)
    const user = userEvent.setup()

    renderQueue()

    await user.click(await screen.findByRole('button', { name: 'Start consultation: Imran Synthetic' }))
    await waitFor(() => expect(changeStatusMock).toHaveBeenCalledWith(data.waitingSecond.id, 'start', undefined))

    // Completing asks for confirmation; with no follow-up date nothing extra is sent.
    await user.click(screen.getByRole('button', { name: 'Complete: Imran Synthetic' }))
    const dialog = screen.getByRole('dialog', { name: 'Complete this visit?' })
    expect(changeStatusMock).toHaveBeenCalledTimes(1)
    await user.click(within(dialog).getByRole('button', { name: 'Complete visit' }))
    await waitFor(() => expect(changeStatusMock).toHaveBeenCalledWith(data.waitingSecond.id, 'complete', undefined))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('records a follow-up date when completing a visit', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue([data.withDoctor])
    changeStatusMock.mockResolvedValue(data.withDoctor)
    const user = userEvent.setup()

    renderQueue()
    await user.click(await screen.findByRole('button', { name: 'Complete: Ravi Synthetic' }))

    const dialog = screen.getByRole('dialog', { name: 'Complete this visit?' })
    // The date, instructions and reminder appear only once a follow-up is required.
    expect(within(dialog).getByRole('radio', { name: 'No' })).toBeChecked()
    expect(within(dialog).queryByLabelText('Follow-up date')).not.toBeInTheDocument()
    expect(within(dialog).queryByLabelText('Remind the patient')).not.toBeInTheDocument()

    await user.click(within(dialog).getByRole('radio', { name: 'Yes' }))
    const followUp = addDays(today, 7)
    fireEvent.change(within(dialog).getByLabelText('Follow-up date'), { target: { value: followUp } })
    await user.type(within(dialog).getByLabelText(/Follow-up instructions/), 'Bring the blood test report.')
    await user.selectOptions(within(dialog).getByLabelText('Remind the patient'), '2')
    await user.click(within(dialog).getByRole('button', { name: 'Complete visit' }))

    await waitFor(() =>
      expect(changeStatusMock).toHaveBeenCalledWith(data.withDoctor.id, 'complete', {
        followUpDate: followUp,
        followUpInstructions: 'Bring the blood test report.',
        reminderDaysBefore: 2,
      }),
    )
  })

  it('asks for the date when a follow-up is required, and sends nothing until it is given', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue([data.withDoctor])
    const user = userEvent.setup()

    renderQueue()
    await user.click(await screen.findByRole('button', { name: 'Complete: Ravi Synthetic' }))

    const dialog = screen.getByRole('dialog', { name: 'Complete this visit?' })
    await user.click(within(dialog).getByRole('radio', { name: 'Yes' }))
    await user.click(within(dialog).getByRole('button', { name: 'Complete visit' }))

    expect(within(dialog).getByRole('alert')).toHaveTextContent('Choose the follow-up date')
    expect(changeStatusMock).not.toHaveBeenCalled()
  })

  it('lets a doctor change the follow-up of a completed visit', async () => {
    const data = todays()
    const saved: FollowUp = {
      appointmentId: data.done.id,
      required: true,
      recallId: 'recall-1',
      followUpDate: addDays(today, 7),
      instructions: 'Bring the blood test report.',
      reminderDaysBefore: 1,
      createdAt: '2027-03-15T04:40:00Z',
      updatedAt: '2027-03-15T04:40:00Z',
      canEdit: true,
    }
    listAppointmentsMock.mockResolvedValue([data.done])
    getFollowUpMock.mockResolvedValue(saved)
    saveFollowUpMock.mockResolvedValue({ ...saved, followUpDate: addDays(today, 14) })
    const user = userEvent.setup()

    auth.user = doctor
    renderQueue()
    await user.click(await screen.findByRole('button', { name: 'Follow-up: Lata Synthetic' }))

    const dialog = await screen.findByRole('dialog', { name: 'Follow-up' })
    expect(await within(dialog).findByLabelText('Follow-up date')).toHaveValue(addDays(today, 7))
    expect(within(dialog).getByLabelText(/Follow-up instructions/)).toHaveValue('Bring the blood test report.')

    fireEvent.change(within(dialog).getByLabelText('Follow-up date'), { target: { value: addDays(today, 14) } })
    await user.selectOptions(within(dialog).getByLabelText('Remind the patient'), '0')
    await user.click(within(dialog).getByRole('button', { name: 'Save follow-up' }))

    await waitFor(() =>
      expect(saveFollowUpMock).toHaveBeenCalledWith(data.done.id, {
        required: true,
        date: addDays(today, 14),
        instructions: 'Bring the blood test report.',
        reminderDays: 0,
      }),
    )
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('shows the follow-up read-only to the front desk', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue([data.done])
    getFollowUpMock.mockResolvedValue({
      appointmentId: data.done.id,
      required: true,
      recallId: 'recall-1',
      followUpDate: addDays(today, 7),
      instructions: 'Bring the blood test report.',
      reminderDaysBefore: 2,
      createdAt: '2027-03-15T04:40:00Z',
      updatedAt: '2027-03-15T04:40:00Z',
      canEdit: false,
    })
    const user = userEvent.setup()

    renderQueue()
    await user.click(await screen.findByRole('button', { name: 'Follow-up: Lata Synthetic' }))

    const dialog = await screen.findByRole('dialog', { name: 'Follow-up' })
    expect(await within(dialog).findByText('Bring the blood test report.')).toBeInTheDocument()
    expect(within(dialog).getByText('2 days before')).toBeInTheDocument()
    expect(within(dialog).queryByRole('radio', { name: 'Yes' })).not.toBeInTheDocument()
    expect(within(dialog).queryByRole('button', { name: 'Save follow-up' })).not.toBeInTheDocument()
  })

  it('does not complete the visit when the dialog is dismissed', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue([data.withDoctor])
    const user = userEvent.setup()

    renderQueue()
    await user.click(await screen.findByRole('button', { name: 'Complete: Ravi Synthetic' }))
    await user.click(screen.getByRole('button', { name: 'Not yet' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(changeStatusMock).not.toHaveBeenCalled()
  })

  it('reports a change that the server refused, and reloads', async () => {
    const data = todays()
    listAppointmentsMock.mockResolvedValue([data.booked])
    changeStatusMock.mockRejectedValue(
      new ApiError(409, 'This appointment is checked in and cannot be changed to checked in.', {
        code: 'INVALID_STATUS',
      }),
    )
    const user = userEvent.setup()

    renderQueue()
    await user.click(await screen.findByRole('button', { name: 'Check in: Asha Synthetic' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The appointment was not changed')
    expect(alert).toHaveTextContent('Asha Synthetic: This appointment is checked in')
    await waitFor(() => expect(listAppointmentsMock.mock.calls.length).toBeGreaterThanOrEqual(2))
  })

  it('filters the queue by doctor', async () => {
    listAppointmentsMock.mockResolvedValue(Object.values(todays()))
    const user = userEvent.setup()

    renderQueue()
    await screen.findByRole('option', { name: 'Dr. Test Alpha Two' })

    await user.selectOptions(screen.getByRole('combobox', { name: 'Doctor' }), DOCTOR_ALPHA_TWO.id)

    await waitFor(() =>
      expect(listAppointmentsMock).toHaveBeenLastCalledWith(
        { from: today, to: today, doctorId: DOCTOR_ALPHA_TWO.id },
        expect.anything(),
      ),
    )
    expect(screen.getByRole('link', { name: 'Add walk-in' })).toHaveAttribute(
      'href',
      `/appointments/new?walkIn=1&doctorId=${DOCTOR_ALPHA_TWO.id}`,
    )
  })

  it("opens on the doctor's own queue when a doctor signs in", async () => {
    auth.user = doctor
    listAppointmentsMock.mockResolvedValue([])

    renderQueue()

    await screen.findByRole('heading', { name: 'No appointments today' })
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: today, to: today, doctorId: DOCTOR_ALPHA.id },
      expect.anything(),
    )
  })

  it('shows an empty state with a way to add a walk-in', async () => {
    listAppointmentsMock.mockResolvedValue([])

    renderQueue()

    expect(await screen.findByRole('heading', { name: 'No appointments today' })).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: 'Add walk-in' })[0]).toHaveAttribute(
      'href',
      '/appointments/new?walkIn=1',
    )
  })

  it('shows a loading state, then an error state that can retry', async () => {
    listAppointmentsMock
      .mockRejectedValueOnce(new ApiError(0, 'Cannot reach the server. Check your connection and try again.'))
      .mockResolvedValue([])
    const user = userEvent.setup()

    renderQueue()

    expect(screen.getByRole('status', { name: 'Loading queue' })).toBeInTheDocument()
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The queue could not be loaded')

    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('heading', { name: 'No appointments today' })).toBeInTheDocument()
  })
})

describe('availableActions', () => {
  const actionsOf = (overrides: Parameters<typeof makeAppointment>[0], on = '2027-03-15') =>
    availableActions(makeAppointment(overrides), on).map((spec) => spec.action)

  it("offers check-in only for today's bookings", () => {
    expect(actionsOf({ status: 'BOOKED', appointmentDate: '2027-03-15' })).toEqual(['check-in', 'no-show', 'cancel'])
    expect(actionsOf({ status: 'BOOKED', appointmentDate: '2027-03-16' })).toEqual(['cancel'])
    expect(actionsOf({ status: 'BOOKED', appointmentDate: '2027-03-14' })).toEqual(['no-show', 'cancel'])
  })

  it('offers the next steps for a waiting patient and a consultation', () => {
    expect(actionsOf({ status: 'CHECKED_IN' })).toEqual(['start', 'complete', 'no-show', 'cancel'])
    expect(actionsOf({ status: 'IN_CONSULTATION' })).toEqual(['complete'])
  })

  it('offers nothing once the visit is over', () => {
    expect(actionsOf({ status: 'COMPLETED' })).toEqual([])
    expect(actionsOf({ status: 'CANCELLED' })).toEqual([])
    expect(actionsOf({ status: 'NO_SHOW' })).toEqual([])
  })
})
