import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { addDays, formatLongDate } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { BookAppointmentPage } from '@/pages/BookAppointmentPage'
import { bookAppointment, getSlots, listDoctors, type SlotsResponse } from '@/services/appointments'
import { ApiError } from '@/services/http'
import { getPatient, listPatients } from '@/services/patients'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO, makeAppointment, makePage, makePatient } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  bookAppointment: vi.fn(),
  getSlots: vi.fn(),
  listDoctors: vi.fn(),
}))

vi.mock('@/services/patients', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/patients')>()),
  getPatient: vi.fn(),
  listPatients: vi.fn(),
}))

const bookMock = vi.mocked(bookAppointment)
const getSlotsMock = vi.mocked(getSlots)
const listDoctorsMock = vi.mocked(listDoctors)
const getPatientMock = vi.mocked(getPatient)
const listPatientsMock = vi.mocked(listPatients)

const today = todayIsoDate()
const tomorrow = addDays(today, 1)
const asha = makePatient()
const ravi = makePatient({ id: 'patient-ravi', patientCode: 'P-000002', fullName: 'Ravi Synthetic', phone: '+910000000112' })

function slotsFor(doctorId: string, date: string): SlotsResponse {
  return {
    doctorId,
    date,
    working: true,
    slots: [
      { time: '09:00:00', available: false },
      { time: '09:15:00', available: true },
      { time: '09:30:00', available: true },
    ],
  }
}

function renderBooking(query = '') {
  return renderPage(<BookAppointmentPage />, { route: `/appointments/new${query}`, path: '/appointments/new' })
}

beforeEach(() => {
  bookMock.mockReset()
  getSlotsMock.mockReset()
  listDoctorsMock.mockReset()
  getPatientMock.mockReset()
  listPatientsMock.mockReset()

  listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA, DOCTOR_ALPHA_TWO])
  listPatientsMock.mockImplementation(async ({ query }) =>
    makePage(query ? [asha, ravi].filter((p) => p.fullName.toLowerCase().includes(query.toLowerCase())) : [asha, ravi]),
  )
  getPatientMock.mockResolvedValue(asha)
  getSlotsMock.mockImplementation(async (doctorId, date) => slotsFor(doctorId, date))
})

describe('BookAppointmentPage', () => {
  it('books a time: patient, doctor, date, time and reason', async () => {
    bookMock.mockResolvedValue(makeAppointment({ appointmentDate: tomorrow }))
    const user = userEvent.setup()

    renderBooking()

    // Patient: search, then choose.
    await user.type(screen.getByRole('searchbox', { name: 'Search patients' }), 'ravi')
    await waitFor(() => expect(screen.queryByRole('button', { name: /Asha Synthetic/ })).not.toBeInTheDocument())
    await user.click(screen.getByRole('button', { name: /Ravi Synthetic/ }))
    expect(screen.getByRole('button', { name: 'Change' })).toBeInTheDocument()

    // Doctor and date.
    await screen.findByRole('option', { name: /Dr\. Test Alpha Two/ })
    await user.selectOptions(screen.getByLabelText('Doctor'), DOCTOR_ALPHA_TWO.id)
    fireEvent.change(screen.getByLabelText('Date'), { target: { value: tomorrow } })

    // Time: the taken slot cannot be chosen.
    const taken = await screen.findByRole('button', { name: '9:00 AM' })
    expect(taken).toBeDisabled()
    expect(screen.getByText('2 of 3 free')).toBeInTheDocument()
    await waitFor(() => expect(getSlotsMock).toHaveBeenLastCalledWith(DOCTOR_ALPHA_TWO.id, tomorrow, expect.anything()))
    await user.click(screen.getByRole('button', { name: '9:30 AM' }))
    expect(screen.getByRole('button', { name: '9:30 AM' })).toHaveAttribute('aria-pressed', 'true')

    await user.type(screen.getByLabelText(/Reason for visit/), ' Fever ')
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    await waitFor(() => expect(bookMock).toHaveBeenCalledTimes(1))
    expect(bookMock.mock.calls[0][0]).toEqual({
      type: 'SCHEDULED',
      patientId: 'patient-ravi',
      doctorId: DOCTOR_ALPHA_TWO.id,
      appointmentDate: tomorrow,
      slotTime: '09:30:00',
      reason: 'Fever',
    })
    await waitFor(() =>
      expect(screen.getByTestId('location')).toHaveTextContent(`/appointments?date=${tomorrow}`),
    )
  })

  it('pre-fills the patient, doctor and date from the link', async () => {
    renderBooking(`?patientId=${asha.id}&doctorId=${DOCTOR_ALPHA.id}&date=${tomorrow}`)

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
    expect(getPatientMock).toHaveBeenCalledWith(asha.id, expect.anything())
    expect(screen.getByLabelText('Date')).toHaveValue(tomorrow)
    await waitFor(() => expect(screen.getByLabelText('Doctor')).toHaveValue(DOCTOR_ALPHA.id))
    await waitFor(() => expect(getSlotsMock).toHaveBeenCalledWith(DOCTOR_ALPHA.id, tomorrow, expect.anything()))
  })

  it('chooses the doctor automatically when the clinic has only one', async () => {
    listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA])

    renderBooking()

    await waitFor(() => expect(screen.getByLabelText('Doctor')).toHaveValue(DOCTOR_ALPHA.id))
    expect(await screen.findByRole('button', { name: '9:15 AM' })).toBeEnabled()
  })

  it('asks for what is missing and sends nothing', async () => {
    const user = userEvent.setup()
    renderBooking()
    await screen.findByRole('option', { name: /Dr\. Test Alpha Two/ })

    await user.click(screen.getByRole('button', { name: 'Book appointment' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a patient.')

    await user.click(await screen.findByRole('button', { name: /Asha Synthetic/ }))
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a doctor.')

    await user.selectOptions(screen.getByLabelText('Doctor'), DOCTOR_ALPHA.id)
    await screen.findByRole('button', { name: '9:15 AM' })
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a time.')

    expect(bookMock).not.toHaveBeenCalled()
  })

  it('says so when the doctor does not work on the chosen day', async () => {
    getSlotsMock.mockResolvedValue({ doctorId: DOCTOR_ALPHA.id, date: today, working: false, slots: [] })

    renderBooking(`?doctorId=${DOCTOR_ALPHA.id}`)

    expect(
      await screen.findByText(`The doctor does not see patients on ${formatLongDate(today)}. Choose another date.`),
    ).toBeInTheDocument()
  })

  it('handles a time that was taken while the form was open', async () => {
    bookMock.mockRejectedValue(
      new ApiError(409, 'This time has just been booked. Please choose another.', { code: 'SLOT_TAKEN' }),
    )
    const user = userEvent.setup()

    renderBooking(`?patientId=${asha.id}&doctorId=${DOCTOR_ALPHA.id}`)
    await screen.findByText('Asha Synthetic')
    await user.click(await screen.findByRole('button', { name: '9:15 AM' }))
    const slotRequestsBefore = getSlotsMock.mock.calls.length

    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('That time was just taken')
    // The free times are reloaded and the stale choice is dropped.
    await waitFor(() => expect(getSlotsMock.mock.calls.length).toBeGreaterThan(slotRequestsBefore))
    await waitFor(() =>
      expect(screen.getByRole('button', { name: '9:15 AM' })).toHaveAttribute('aria-pressed', 'false'),
    )
    expect(screen.getByTestId('location')).toHaveTextContent('/appointments/new')
  })

  it('explains a duplicate booking', async () => {
    bookMock.mockRejectedValue(
      new ApiError(409, 'Asha Synthetic already has an appointment with Dr. Test Alpha on this day.', {
        code: 'DUPLICATE_APPOINTMENT',
      }),
    )
    const user = userEvent.setup()

    renderBooking(`?patientId=${asha.id}&doctorId=${DOCTOR_ALPHA.id}`)
    await screen.findByText('Asha Synthetic')
    await user.click(await screen.findByRole('button', { name: '9:15 AM' }))
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('This patient is already booked')
    expect(alert).toHaveTextContent('already has an appointment with Dr. Test Alpha')
  })

  it('adds a walk-in without a date or time and returns to the queue', async () => {
    bookMock.mockResolvedValue(makeAppointment({ type: 'WALK_IN', status: 'CHECKED_IN', tokenNumber: 4 }))
    const user = userEvent.setup()

    renderBooking(`?walkIn=1&patientId=${asha.id}&doctorId=${DOCTOR_ALPHA.id}`)

    expect(screen.getByRole('heading', { level: 1, name: 'Add walk-in' })).toBeInTheDocument()
    await screen.findByText('Asha Synthetic')
    expect(screen.queryByLabelText('Date')).not.toBeInTheDocument()
    expect(getSlotsMock).not.toHaveBeenCalled()
    await waitFor(() => expect(screen.getByLabelText('Doctor')).toHaveValue(DOCTOR_ALPHA.id))

    await user.click(screen.getByRole('button', { name: 'Add to queue' }))

    await waitFor(() => expect(bookMock).toHaveBeenCalledTimes(1))
    expect(bookMock.mock.calls[0][0]).toEqual({
      type: 'WALK_IN',
      patientId: asha.id,
      doctorId: DOCTOR_ALPHA.id,
      reason: null,
    })
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent(/^\/queue$/))
  })

  it('switches between booking a time and a walk-in', async () => {
    const user = userEvent.setup()
    renderBooking(`?doctorId=${DOCTOR_ALPHA.id}`)

    const type = screen.getByRole('group', { name: 'Appointment type' })
    expect(within(type).getByRole('button', { name: 'Book a time' })).toHaveAttribute('aria-pressed', 'true')
    await screen.findByRole('button', { name: '9:15 AM' })

    await user.click(within(type).getByRole('button', { name: 'Walk-in now' }))

    expect(screen.queryByRole('button', { name: '9:15 AM' })).not.toBeInTheDocument()
    expect(screen.getByText(/joins today's queue straight away/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add to queue' })).toBeInTheDocument()
  })
})
