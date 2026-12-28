import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { addDays, formatLongDate, weekDates } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { AppointmentsPage } from '@/pages/AppointmentsPage'
import {
  changeAppointmentStatus,
  listAppointments,
  listDoctors,
  type AppointmentListParams,
} from '@/services/appointments'
import { ApiError } from '@/services/http'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO, makeAppointment, patientRef } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  listAppointments: vi.fn(),
  listDoctors: vi.fn(),
  changeAppointmentStatus: vi.fn(),
}))

const listAppointmentsMock = vi.mocked(listAppointments)
const listDoctorsMock = vi.mocked(listDoctors)
const changeStatusMock = vi.mocked(changeAppointmentStatus)

const today = todayIsoDate()
const week = weekDates(today)
// Another day in the same week as today, so it is on the strip.
const otherDay = week[0] === today ? week[1] : week[0]

const asha = makeAppointment({ appointmentDate: today, slotTime: '10:15:00' })
const ravi = makeAppointment({
  appointmentDate: today,
  slotTime: '11:00:00',
  status: 'CANCELLED',
  cancelReason: 'Patient is travelling',
  patient: patientRef('Ravi Synthetic', 'P-000002', '+910000000112'),
})
const meena = makeAppointment({
  appointmentDate: otherDay,
  slotTime: '09:00:00',
  patient: patientRef('Meena Synthetic', 'P-000003', '+910000000113'),
})

/** Answers like the API: by date range, doctor and status. */
function serve(all = [asha, ravi, meena]) {
  listAppointmentsMock.mockImplementation(async (params: AppointmentListParams) =>
    all.filter(
      (a) =>
        a.appointmentDate >= params.from &&
        a.appointmentDate <= params.to &&
        (!params.doctorId || a.doctor.id === params.doctorId) &&
        (!params.statuses || params.statuses.includes(a.status)),
    ),
  )
}

function renderCalendar(route = '/appointments') {
  return renderPage(<AppointmentsPage />, { route, path: '/appointments' })
}

function dayButton(date: string) {
  return screen.getByRole('button', { name: new RegExp(`^${formatLongDate(date)}, `) })
}

beforeEach(() => {
  listAppointmentsMock.mockReset()
  listDoctorsMock.mockReset()
  changeStatusMock.mockReset()
  listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA, DOCTOR_ALPHA_TWO])
})

describe('AppointmentsPage', () => {
  it("shows today's appointments by default", async () => {
    serve()

    renderCalendar()

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
    expect(screen.getByText('Ravi Synthetic')).toBeInTheDocument()
    expect(screen.getByText('Cancelled: Patient is travelling')).toBeInTheDocument()
    expect(screen.queryByText('Meena Synthetic')).not.toBeInTheDocument()
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: today, to: today, doctorId: undefined, statuses: undefined },
      expect.anything(),
    )
  })

  it('shows the week with a count of appointments on each day', async () => {
    serve()

    renderCalendar()

    await screen.findByText('Asha Synthetic')
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: week[0], to: week[6], doctorId: undefined },
      expect.anything(),
    )
    // Today has one live appointment (the cancelled one is not counted); the other day has one.
    await waitFor(() => expect(dayButton(today)).toHaveAccessibleName(`${formatLongDate(today)}, 1 appointment`))
    expect(dayButton(otherDay)).toHaveAccessibleName(`${formatLongDate(otherDay)}, 1 appointment`)
    expect(dayButton(today)).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getAllByRole('button', { name: /appointments?$/ })).toHaveLength(7)
  })

  it('opens another day from the week strip', async () => {
    serve()
    const user = userEvent.setup()

    renderCalendar()
    await screen.findByText('Asha Synthetic')

    await user.click(dayButton(otherDay))

    expect(await screen.findByText('Meena Synthetic')).toBeInTheDocument()
    expect(screen.queryByText('Asha Synthetic')).not.toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent(`/appointments?date=${otherDay}`)
    expect(dayButton(otherDay)).toHaveAttribute('aria-pressed', 'true')
  })

  it('moves a week at a time and comes back with Today', async () => {
    serve()
    const user = userEvent.setup()

    renderCalendar()
    await screen.findByText('Asha Synthetic')

    await user.click(screen.getByRole('button', { name: 'Next week' }))

    expect(await screen.findByRole('heading', { name: 'No appointments on this day' })).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent(`/appointments?date=${addDays(today, 7)}`)

    await user.click(screen.getByRole('button', { name: 'Today' }))

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/appointments$/)
    expect(screen.getByRole('button', { name: 'Today' })).toBeDisabled()
  })

  it('filters by status', async () => {
    serve()
    const user = userEvent.setup()

    renderCalendar()
    await screen.findByText('Asha Synthetic')

    await user.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'CANCELLED')

    await waitFor(() => expect(screen.queryByText('Asha Synthetic')).not.toBeInTheDocument())
    expect(screen.getByText('Ravi Synthetic')).toBeInTheDocument()
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: today, to: today, doctorId: undefined, statuses: ['CANCELLED'] },
      expect.anything(),
    )
    expect(screen.getByTestId('location')).toHaveTextContent('/appointments?status=CANCELLED')
  })

  it('filters by doctor, and the filters can be cleared when nothing matches', async () => {
    serve()
    const user = userEvent.setup()

    renderCalendar()
    await screen.findByRole('option', { name: 'Dr. Test Alpha Two' })

    await user.selectOptions(screen.getByRole('combobox', { name: 'Doctor' }), DOCTOR_ALPHA_TWO.id)

    expect(await screen.findByRole('heading', { name: 'No appointments match the filters' })).toBeInTheDocument()
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: today, to: today, doctorId: DOCTOR_ALPHA_TWO.id, statuses: undefined },
      expect.anything(),
    )
    // The week counts follow the doctor filter too.
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: week[0], to: week[6], doctorId: DOCTOR_ALPHA_TWO.id },
      expect.anything(),
    )

    await user.click(screen.getByRole('button', { name: 'Clear filters' }))

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/appointments$/)
  })

  it('reads the date and filters from the URL', async () => {
    serve()

    renderCalendar(`/appointments?date=${otherDay}&status=BOOKED&doctorId=${DOCTOR_ALPHA.id}`)

    expect(await screen.findByText('Meena Synthetic')).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('BOOKED')
    expect(listAppointmentsMock).toHaveBeenCalledWith(
      { from: otherDay, to: otherDay, doctorId: DOCTOR_ALPHA.id, statuses: ['BOOKED'] },
      expect.anything(),
    )
  })

  it('cancels an appointment after confirmation, with the reason', async () => {
    serve()
    changeStatusMock.mockResolvedValue({ ...asha, status: 'CANCELLED' })
    const user = userEvent.setup()

    renderCalendar()
    await user.click(await screen.findByRole('button', { name: 'Cancel: Asha Synthetic' }))

    const dialog = screen.getByRole('dialog', { name: 'Cancel this appointment?' })
    expect(dialog).toHaveTextContent('Asha Synthetic with Dr. Test Alpha')
    expect(changeStatusMock).not.toHaveBeenCalled()

    await user.type(within(dialog).getByLabelText('Reason (optional)'), 'Patient is unwell')
    await user.click(within(dialog).getByRole('button', { name: 'Cancel appointment' }))

    await waitFor(() => expect(changeStatusMock).toHaveBeenCalledWith(asha.id, 'cancel', { reason: 'Patient is unwell' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('does not cancel when the dialog is dismissed', async () => {
    serve()
    const user = userEvent.setup()

    renderCalendar()
    await user.click(await screen.findByRole('button', { name: 'Cancel: Asha Synthetic' }))
    await user.click(screen.getByRole('button', { name: 'Keep appointment' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Cancel: Asha Synthetic' }))
    await user.keyboard('{Escape}')

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(changeStatusMock).not.toHaveBeenCalled()
  })

  it('shows an error state that can retry', async () => {
    listAppointmentsMock.mockRejectedValue(new ApiError(500, 'Something went wrong. Please try again.'))
    const user = userEvent.setup()

    renderCalendar()

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Appointments could not be loaded')

    serve()
    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
  })
})
