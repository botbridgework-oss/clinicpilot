import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { OnlineBookingPanel } from '@/components/booking/OnlineBookingPanel'
import { formatLongDate } from '@/lib/datetime'
import { DoctorPage, openingHours } from '@/pages/DoctorPage'
import { ManageBookingPage } from '@/pages/ManageBookingPage'
import { PublicBookingPage } from '@/pages/PublicBookingPage'
import { ApiError } from '@/services/http'
import {
  answerChangeRequest,
  bookOnline,
  getBooking,
  getBookingDesk,
  getBookingPage,
  getDoctorPage,
  getFreeTimes,
  getFreeTimesForBooking,
  requestCancellation,
  requestReschedule,
  type BookingView,
  type ChangeRequestRow,
} from '@/services/onlineBooking'
import { renderPage } from '@/test/render'

vi.mock('@/services/onlineBooking', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/onlineBooking')>()),
  getBookingPage: vi.fn(),
  getDoctorPage: vi.fn(),
  getFreeTimes: vi.fn(),
  bookOnline: vi.fn(),
  getBooking: vi.fn(),
  getFreeTimesForBooking: vi.fn(),
  requestCancellation: vi.fn(),
  requestReschedule: vi.fn(),
  getBookingDesk: vi.fn(),
  answerChangeRequest: vi.fn(),
}))

const TOKEN = 'synthetic-token-0123456789abcdefgh'
const DAYS = [
  { date: '2027-03-16', times: ['09:00:00', '10:15:00'] },
  { date: '2027-03-17', times: ['11:30:00'] },
]
const doctors = [
  { id: 'd1', fullName: 'Dr. Test Alpha', specialization: 'General Physician' },
  { id: 'd2', fullName: 'Dr. Test Alpha Two', specialization: null },
]
const view: BookingView = {
  clinicName: 'Synthetic Clinic A',
  clinicPhone: '+910000000100',
  doctorId: 'd1',
  doctorName: 'Dr. Test Alpha',
  date: '2027-03-16',
  time: '10:15:00',
  status: 'BOOKED',
  canRequestChange: true,
  canReschedule: true,
  lastRequest: null,
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(getBookingPage).mockResolvedValue({ clinicName: 'Synthetic Clinic A', clinicPhone: '+910000000100', doctors })
  vi.mocked(getFreeTimes).mockResolvedValue(DAYS)
  vi.mocked(getFreeTimesForBooking).mockResolvedValue(DAYS)
  vi.mocked(getBooking).mockResolvedValue(view)
})

describe('the public booking page', () => {
  const render = (query = '') =>
    renderPage(<PublicBookingPage />, { route: `/book/${TOKEN}${query}`, path: '/book/:token' })

  async function fillIn(user: ReturnType<typeof userEvent.setup>) {
    await user.selectOptions(await screen.findByLabelText(/Doctor/), 'd1')
    await user.selectOptions(await screen.findByLabelText(/Date/), '2027-03-16')
    await user.click(screen.getByRole('button', { name: '10:15 AM' }))
    await user.type(screen.getByLabelText(/full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '9812345678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
  }

  it('books the chosen time and opens the private page of the booking', async () => {
    const user = userEvent.setup()
    vi.mocked(bookOnline).mockResolvedValue({ manageToken: 'private-1', booking: view })
    render('?from=qr')
    await fillIn(user)
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/booking/private-1'))
    expect(bookOnline).toHaveBeenCalledWith(TOKEN, {
      fullName: 'Asha Synthetic',
      phone: '9812345678',
      gender: 'FEMALE',
      doctorId: 'd1',
      date: '2027-03-16',
      time: '10:15:00',
      whatsappOptIn: false,
      fromQr: true,
      leaveBlank: '',
    })
  })

  it('points out what is missing', async () => {
    const user = userEvent.setup()
    render()
    await user.click(await screen.findByRole('button', { name: 'Book appointment' }))
    expect(screen.getByText('Choose a doctor')).toBeInTheDocument()
    expect(screen.getByText('Name is required')).toBeInTheDocument()
    expect(screen.getByText('Enter a valid 10-digit Indian mobile number')).toBeInTheDocument()
    expect(bookOnline).not.toHaveBeenCalled()
  })

  it('offers the times again when the chosen one has just gone', async () => {
    const user = userEvent.setup()
    vi.mocked(bookOnline).mockRejectedValue(new ApiError(409, 'This time has just been booked.', { code: 'SLOT_TAKEN' }))
    render()
    await fillIn(user)
    vi.mocked(getFreeTimes).mockResolvedValue([{ date: '2027-03-16', times: ['09:00:00'] }])
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    expect(await screen.findByText('This time has just been booked.')).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('button', { name: '10:15 AM' })).not.toBeInTheDocument())
    expect(screen.getByLabelText(/full name/)).toHaveValue('Asha Synthetic')
  })

  it('says so when online booking is off', async () => {
    vi.mocked(getBookingPage).mockRejectedValue(new ApiError(404, 'Not found'))
    render()
    expect(await screen.findByText('Online booking is not available')).toBeInTheDocument()
  })
})

describe('a doctor’s own page', () => {
  const render = () => renderPage(<DoctorPage />, { route: '/dr/test-alpha?from=qr', path: '/dr/:slug' })

  it('shows the doctor and books a time with them', async () => {
    const user = userEvent.setup()
    vi.mocked(getDoctorPage).mockResolvedValue({
      ...doctors[0], qualification: 'MBBS', speciality: 'General Physician', clinicName: 'Synthetic Clinic A',
      clinicPhone: '+910000000100', address: '1 Synthetic Street', city: 'Pune', state: 'Maharashtra', pincode: '411001',
      hours: [], bookingToken: TOKEN,
    })
    vi.mocked(bookOnline).mockResolvedValue({ manageToken: 'private-1', booking: view })
    render()

    expect(await screen.findByRole('heading', { level: 1, name: 'Dr. Test Alpha' })).toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: 'Book appointment' }))
    expect(screen.getByText('Choose a time')).toBeInTheDocument()

    // The first day is open already; another can be chosen.
    expect(screen.getByRole('button', { name: '9:00 AM' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: formatLongDate('2027-03-17') }))
    await user.click(screen.getByRole('button', { name: '11:30 AM' }))
    await user.type(screen.getByLabelText(/full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '9812345678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.click(screen.getByRole('button', { name: 'Book appointment' }))

    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/booking/private-1'))
    expect(bookOnline).toHaveBeenCalledWith(
      TOKEN,
      expect.objectContaining({ doctorId: 'd1', date: '2027-03-17', time: '11:30:00', fromQr: true }),
    )
  })

  it('says so when the page is not available', async () => {
    vi.mocked(getDoctorPage).mockRejectedValue(new ApiError(404, 'Not found'))
    render()
    expect(await screen.findByText('This doctor’s page is not available')).toBeInTheDocument()
  })

  it('puts days with the same hours on one line', () => {
    const at = (weekday: number, startTime: string, endTime: string) => ({ weekday, startTime, endTime })
    expect(
      openingHours([at(1, '10:00:00', '13:00:00'), at(2, '10:00:00', '13:00:00'), at(4, '10:00:00', '13:00:00')]),
    ).toEqual([
      { days: 'Mon–Tue', times: '10:00 AM – 1:00 PM' },
      { days: 'Thu', times: '10:00 AM – 1:00 PM' },
    ])
  })
})

describe('the private page of a booking', () => {
  const render = () => renderPage(<ManageBookingPage />, { route: '/booking/private-1', path: '/booking/:manageToken' })

  it('shows the token and how many are waiting ahead after check-in', async () => {
    vi.mocked(getBooking).mockResolvedValue({
      ...view,
      status: 'CHECKED_IN',
      canRequestChange: false,
      queue: { token: 11, ahead: 4, nowSeeing: 6 },
    })
    render()
    const place = await screen.findByRole('region', { name: 'Your place in the queue' })
    expect(place).toHaveTextContent('11')
    expect(place).toHaveTextContent('4 people waiting ahead of you')
    expect(place).toHaveTextContent('Now with the doctor: token 6')
  })

  it('shows the appointment and sends a cancellation request', async () => {
    const user = userEvent.setup()
    vi.mocked(requestCancellation).mockResolvedValue({
      ...view,
      canRequestChange: false,
      lastRequest: { type: 'CANCEL', requestedDate: null, requestedTime: null, status: 'PENDING' },
    })
    render()
    expect(await screen.findByText(formatLongDate('2027-03-16'))).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Ask to cancel' }))
    await user.type(screen.getByLabelText(/Message to the clinic/), 'Travelling')
    await user.click(screen.getByRole('button', { name: 'Send request' }))

    expect(await screen.findByText('Waiting for the clinic')).toBeInTheDocument()
    expect(requestCancellation).toHaveBeenCalledWith('private-1', 'Travelling')
    expect(screen.queryByRole('button', { name: 'Ask to cancel' })).not.toBeInTheDocument()
  })

  it('asks for a new time', async () => {
    const user = userEvent.setup()
    vi.mocked(requestReschedule).mockResolvedValue(view)
    render()
    await user.click(await screen.findByRole('button', { name: 'Ask to reschedule' }))
    await user.click(screen.getByRole('button', { name: 'Send request' }))
    expect(await screen.findByText('Choose a date')).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText(/Date/), '2027-03-17')
    await user.click(screen.getByRole('button', { name: '11:30 AM' }))
    await user.click(screen.getByRole('button', { name: 'Send request' }))
    await waitFor(() =>
      expect(requestReschedule).toHaveBeenCalledWith('private-1', { date: '2027-03-17', time: '11:30:00', note: null }),
    )
  })
})

describe('online bookings on the dashboard', () => {
  const request: ChangeRequestRow = {
    id: 'q1',
    type: 'RESCHEDULE',
    appointmentId: 'a1',
    date: '2027-03-16',
    time: '10:15:00',
    requestedDate: '2027-03-17',
    requestedTime: '11:30:00',
    note: 'Travelling',
    patientId: 'p1',
    patientName: 'Asha Synthetic',
    patientPhone: '+910000000111',
    doctorName: 'Dr. Test Alpha',
    createdAt: '2027-03-15T04:30:00Z',
  }

  it('shows nothing when there is nothing', async () => {
    vi.mocked(getBookingDesk).mockResolvedValue({ bookings: [], requests: [] })
    renderPage(<OnlineBookingPanel />)
    await waitFor(() => expect(getBookingDesk).toHaveBeenCalled())
    expect(screen.queryByText(/Online bookings/)).not.toBeInTheDocument()
  })

  it('lists bookings with their source, and answers requests', async () => {
    const user = userEvent.setup()
    vi.mocked(getBookingDesk).mockResolvedValue({
      bookings: [
        { ...request, source: 'QR', patientCode: 'P-000001', bookedName: 'Kiran Synthetic', bookedAt: request.createdAt },
      ],
      requests: [request],
    })
    vi.mocked(answerChangeRequest).mockRejectedValueOnce(new ApiError(409, 'Taken', { code: 'SLOT_TAKEN' }))
    renderPage(<OnlineBookingPanel />)

    const list = await screen.findByRole('list', { name: 'Newest online bookings' })
    expect(within(list).getByText('Online · QR code')).toBeInTheDocument()
    expect(within(list).getByText('Booked under the name Kiran Synthetic')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Accept: Asha Synthetic' }))
    expect(await screen.findByText(/The new time has been booked by someone else/)).toBeInTheDocument()
    vi.mocked(answerChangeRequest).mockResolvedValue()
    await user.click(screen.getByRole('button', { name: 'Decline: Asha Synthetic' }))
    await waitFor(() => expect(answerChangeRequest).toHaveBeenLastCalledWith('q1', 'decline'))
  })
})
