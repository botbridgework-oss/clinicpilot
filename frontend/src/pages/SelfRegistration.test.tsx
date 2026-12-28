import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { PendingRegistrations } from '@/components/patients/PendingRegistrations'
import { isLocalOnly, QrRegistrationPage } from '@/pages/QrRegistrationPage'
import { SelfRegistrationPage, validateSelfRegistration } from '@/pages/SelfRegistrationPage'
import { bookAppointment, listDoctors } from '@/services/appointments'
import type { UserInfo } from '@/services/auth'
import { getClinic } from '@/services/clinic'
import { ApiError } from '@/services/http'
import { bookingUrl, getBookingSettings, getDoctorPages, saveBookingSettings } from '@/services/onlineBooking'
import {
  confirmRegistrationRequest,
  createRegistrationLink,
  getRegistrationClinic,
  getRegistrationLink,
  listRegistrationRequests,
  registrationUrl,
  rejectRegistrationRequest,
  removeRegistrationLink,
  submitSelfRegistration,
  type RegistrationRequest,
} from '@/services/selfRegistration'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO } from '@/test/fixtures'
import { renderPage } from '@/test/render'

const auth = vi.hoisted(() => ({ user: null as unknown }))
vi.mock('@/hooks/useAuth', () => ({
  useAuth: () => ({ user: auth.user, sessionEnd: null, login: vi.fn(), logout: vi.fn() }),
}))
vi.mock('@/services/selfRegistration', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/selfRegistration')>()),
  getRegistrationClinic: vi.fn(),
  submitSelfRegistration: vi.fn(),
  getRegistrationLink: vi.fn(),
  createRegistrationLink: vi.fn(),
  removeRegistrationLink: vi.fn(),
  listRegistrationRequests: vi.fn(),
  confirmRegistrationRequest: vi.fn(),
  rejectRegistrationRequest: vi.fn(),
}))
vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  listDoctors: vi.fn(),
  bookAppointment: vi.fn(),
}))
vi.mock('@/services/onlineBooking', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/onlineBooking')>()),
  getBookingSettings: vi.fn(),
  getDoctorPages: vi.fn(),
  saveBookingSettings: vi.fn(),
}))
vi.mock('@/services/clinic', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/clinic')>()),
  getClinic: vi.fn(),
}))
vi.mock('qrcode', () => ({ default: { toDataURL: vi.fn(async (text: string) => `data:image/png;qr,${text}`) } }))

const TOKEN = 'synthetic-token-0123456789abcdefgh'
const owner: UserInfo = { id: DOCTOR_ALPHA.id, fullName: 'Dr. Test Alpha', role: 'DOCTOR', owner: true, clinicId: 'c1', clinicName: 'Synthetic Clinic A' }
const receptionist: UserInfo = { ...owner, id: 'r1', fullName: 'Reception Alpha', role: 'RECEPTIONIST', owner: false }

const asha: RegistrationRequest = {
  id: 'req-1',
  fullName: 'Asha Synthetic',
  phone: '+919812345678',
  gender: 'FEMALE',
  dateOfBirth: null,
  ageYears: 34,
  address: null,
  city: 'Pune',
  pincode: null,
  allergies: 'Synthetic allergy',
  whatsappOptIn: true,
  createdAt: '2027-03-15T04:30:00Z',
}

beforeEach(() => {
  vi.clearAllMocks()
  auth.user = owner
  vi.mocked(getClinic).mockResolvedValue({ name: 'Synthetic Clinic A', demoMode: false } as Awaited<ReturnType<typeof getClinic>>)
  vi.mocked(getRegistrationClinic).mockResolvedValue({ clinicName: 'Synthetic Clinic A', bookingEnabled: false })
  vi.mocked(getBookingSettings).mockResolvedValue({ enabled: false, maxDaysAhead: 30, minNoticeMinutes: 60, listed: false })
  vi.mocked(getDoctorPages).mockResolvedValue([{ doctorId: 'd1', fullName: 'Dr. Test Alpha', slug: 'test-alpha' }])
  vi.mocked(listDoctors).mockResolvedValue([DOCTOR_ALPHA_TWO, DOCTOR_ALPHA])
})

type Registered = Awaited<ReturnType<typeof confirmRegistrationRequest>>
const registered = { id: 'p1', patientCode: 'P-000007', fullName: 'Asha Synthetic' } as Registered

describe('the form a patient opens from the QR code', () => {
  function renderForm() {
    return renderPage(<SelfRegistrationPage />, { route: `/register/${TOKEN}`, path: '/register/:token' })
  }

  it('sends what the patient entered and thanks them', async () => {
    const user = userEvent.setup()
    vi.mocked(submitSelfRegistration).mockResolvedValue()
    renderForm()

    expect(await screen.findByRole('heading', { level: 1, name: 'Synthetic Clinic A' })).toBeInTheDocument()
    await user.type(screen.getByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '98123 45678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.type(screen.getByLabelText(/age in years/), '34')
    await user.click(screen.getByLabelText(/WhatsApp/))
    await user.click(screen.getByRole('button', { name: 'Send to the front desk' }))

    await waitFor(() =>
      expect(submitSelfRegistration).toHaveBeenCalledWith(TOKEN, {
        fullName: 'Asha Synthetic',
        phone: '98123 45678',
        gender: 'FEMALE',
        dateOfBirth: null,
        ageYears: 34,
        address: null,
        city: null,
        pincode: null,
        allergies: null,
        whatsappOptIn: true,
      }),
    )
    expect(await screen.findByRole('heading', { name: 'Thank you, Asha Synthetic' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('tell the front desk your name')
  })

  it('offers booking on the same code when the clinic has switched it on', async () => {
    vi.mocked(getRegistrationClinic).mockResolvedValue({ clinicName: 'Synthetic Clinic A', bookingEnabled: true })
    renderForm()

    expect(await screen.findByRole('link', { name: 'Book an appointment' })).toHaveAttribute(
      'href',
      `/book/${TOKEN}?from=qr`,
    )
  })

  it('points out what is missing before sending anything', async () => {
    const user = userEvent.setup()
    renderForm()
    await screen.findByRole('heading', { level: 1, name: 'Synthetic Clinic A' })

    await user.click(screen.getByRole('button', { name: 'Send to the front desk' }))

    expect(screen.getByText('Name is required')).toBeInTheDocument()
    expect(screen.getByText('Enter a valid 10-digit Indian mobile number')).toBeInTheDocument()
    expect(screen.getByText('Gender is required')).toBeInTheDocument()
    expect(submitSelfRegistration).not.toHaveBeenCalled()
  })

  it('sends people to the desk when the link is not in use', async () => {
    vi.mocked(getRegistrationClinic).mockRejectedValue(new ApiError(404, 'Not found'))
    renderForm()

    expect(await screen.findByText('This registration link is not in use')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Send to the front desk' })).not.toBeInTheDocument()
  })

  it('validates like the server', () => {
    const valid = { fullName: 'A', phone: '9812345678', gender: 'MALE', dateOfBirth: '', ageYears: '', address: '', city: '', pincode: '', allergies: '', whatsappOptIn: false }
    expect(validateSelfRegistration(valid)).toEqual({})
    expect(validateSelfRegistration({ ...valid, ageYears: '130', pincode: '12' })).toMatchObject({
      ageYears: expect.any(String),
      pincode: expect.any(String),
    })
    expect(validateSelfRegistration({ ...valid, phone: '0000000111' })).toHaveProperty('phone')
  })
})

describe('the QR code page', () => {
  it('lets the owner switch it on, then shows the code for the clinic link', async () => {
    const user = userEvent.setup()
    vi.mocked(getRegistrationLink).mockResolvedValue({ enabled: false, token: null })
    vi.mocked(createRegistrationLink).mockResolvedValue({ enabled: true, token: TOKEN })
    renderPage(<QrRegistrationPage />)

    await user.click(await screen.findByRole('button', { name: 'Switch on QR registration' }))

    const url = registrationUrl(TOKEN)
    expect(await screen.findByText(url)).toBeInTheDocument()
    expect(await screen.findByRole('img', { name: 'Registration QR code' })).toHaveAttribute('src', `data:image/png;qr,${url}`)
    expect(screen.getByRole('button', { name: 'Print poster' })).toBeEnabled()
  })

  it('lets the owner switch on online booking, which uses the same link', async () => {
    const user = userEvent.setup()
    vi.mocked(getRegistrationLink).mockResolvedValue({ enabled: true, token: TOKEN })
    vi.mocked(saveBookingSettings).mockImplementation(async (settings) => settings)
    renderPage(<QrRegistrationPage />)

    await user.click(await screen.findByRole('button', { name: 'Switch on online booking' }))

    expect(await screen.findByText(bookingUrl(TOKEN))).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('How far ahead'), '14')
    await waitFor(() =>
      expect(vi.mocked(saveBookingSettings).mock.lastCall?.[0]).toEqual({ enabled: true, maxDaysAhead: 14, minNoticeMinutes: 60, listed: false }),
    )
    await user.click(screen.getByRole('checkbox', { name: /Find a doctor/ }))
    await waitFor(() => expect(vi.mocked(saveBookingSettings).mock.lastCall?.[0]).toMatchObject({ enabled: true, listed: true }))
    // Listed clinics get a page and a code for each doctor.
    expect(await screen.findByRole('img', { name: 'QR code for Dr. Test Alpha' })).toHaveAttribute(
      'src',
      expect.stringMatching(/\/dr\/test-alpha\?from=qr$/),
    )
  })

  it('replaces the code only after the owner confirms', async () => {
    const user = userEvent.setup()
    vi.mocked(getRegistrationLink).mockResolvedValue({ enabled: true, token: TOKEN })
    vi.mocked(createRegistrationLink).mockResolvedValue({ enabled: true, token: `${TOKEN}-new` })
    renderPage(<QrRegistrationPage />)

    await user.click(await screen.findByRole('button', { name: 'Replace code' }))
    expect(createRegistrationLink).not.toHaveBeenCalled()
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Replace code' }))

    expect(await screen.findByText(registrationUrl(`${TOKEN}-new`))).toBeInTheDocument()
    expect(removeRegistrationLink).not.toHaveBeenCalled()
  })

  it('shows the code to other staff without the controls to change it', async () => {
    auth.user = receptionist
    vi.mocked(getRegistrationLink).mockResolvedValue({ enabled: true, token: TOKEN })
    renderPage(<QrRegistrationPage />)

    expect(await screen.findByRole('img', { name: 'Registration QR code' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Replace code' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Switch off' })).not.toBeInTheDocument()
  })

  it('knows when the address only works on this computer', () => {
    expect(isLocalOnly('localhost')).toBe(true)
    expect(isLocalOnly('127.0.0.1')).toBe(true)
    expect(isLocalOnly('clinic.example')).toBe(false)
  })
})

describe('requests waiting at the front desk', () => {
  it('shows nothing when nobody is waiting', async () => {
    vi.mocked(listRegistrationRequests).mockResolvedValue([])
    const { container } = renderPage(<PendingRegistrations />)

    await waitFor(() => expect(listRegistrationRequests).toHaveBeenCalled())
    expect(container.querySelector('ul')).toBeNull()
  })

  it('confirms a request', async () => {
    const user = userEvent.setup()
    vi.mocked(listRegistrationRequests).mockResolvedValueOnce([asha]).mockResolvedValue([])
    vi.mocked(confirmRegistrationRequest).mockResolvedValue(registered)
    renderPage(<PendingRegistrations />)

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
    expect(screen.getByText('+91 98123 45678 · Female · 34 years · Pune')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Confirm Asha Synthetic' }))

    await waitFor(() => expect(confirmRegistrationRequest).toHaveBeenCalledWith('req-1'))
    expect(await screen.findByRole('status')).toHaveTextContent('Asha Synthetic is registered as P-000007.')
    await waitFor(() => expect(screen.queryByRole('list')).not.toBeInTheDocument())
    expect(bookAppointment).not.toHaveBeenCalled()
  })

  it('confirms and adds the patient to the signed-in doctor’s queue in one step', async () => {
    const user = userEvent.setup()
    vi.mocked(listRegistrationRequests).mockResolvedValueOnce([asha]).mockResolvedValue([])
    vi.mocked(confirmRegistrationRequest).mockResolvedValue(registered)
    vi.mocked(bookAppointment).mockResolvedValue({ tokenNumber: 4 } as Awaited<ReturnType<typeof bookAppointment>>)
    renderPage(<PendingRegistrations />)

    // Defaults to the signed-in doctor, not simply the first in the list.
    expect(await screen.findByLabelText('Add to the queue of')).toHaveValue(DOCTOR_ALPHA.id)
    await user.click(
      screen.getByRole('button', { name: 'Confirm Asha Synthetic and add to the queue of Dr. Test Alpha' }),
    )

    await waitFor(() =>
      expect(bookAppointment).toHaveBeenCalledWith({ type: 'WALK_IN', patientId: 'p1', doctorId: DOCTOR_ALPHA.id, reason: null }),
    )
    expect(await screen.findByRole('status')).toHaveTextContent(
      "Asha Synthetic is registered as P-000007 and is in Dr. Test Alpha's queue with token 4.",
    )
    expect(screen.getByRole('link', { name: 'Open patient' })).toHaveAttribute('href', '/patients/p1')
  })

  it('queues for the doctor the desk chooses', async () => {
    const user = userEvent.setup()
    auth.user = receptionist
    vi.mocked(listRegistrationRequests).mockResolvedValueOnce([asha]).mockResolvedValue([])
    vi.mocked(confirmRegistrationRequest).mockResolvedValue(registered)
    vi.mocked(bookAppointment).mockResolvedValue({ tokenNumber: 1 } as Awaited<ReturnType<typeof bookAppointment>>)
    renderPage(<PendingRegistrations />)

    await user.selectOptions(await screen.findByLabelText('Add to the queue of'), DOCTOR_ALPHA.id)
    await user.click(screen.getByRole('button', { name: /Confirm Asha Synthetic and add to the queue of Dr\. Test Alpha$/ }))

    await waitFor(() => expect(bookAppointment).toHaveBeenCalledWith(expect.objectContaining({ doctorId: DOCTOR_ALPHA.id })))
  })

  it('says so when the patient was registered but could not be queued', async () => {
    const user = userEvent.setup()
    vi.mocked(listRegistrationRequests).mockResolvedValueOnce([asha]).mockResolvedValue([])
    vi.mocked(confirmRegistrationRequest).mockResolvedValue(registered)
    vi.mocked(bookAppointment).mockRejectedValue(new ApiError(409, 'The doctor is not available.'))
    renderPage(<PendingRegistrations />)

    await user.click(await screen.findByRole('button', { name: /and add to the queue of/ }))

    expect(await screen.findByRole('status')).toHaveTextContent(
      'Asha Synthetic is registered as P-000007, but was not added to the queue: The doctor is not available.',
    )
  })

  it('does not queue anyone when the person turns out to be registered already', async () => {
    const user = userEvent.setup()
    vi.mocked(listRegistrationRequests).mockResolvedValue([asha])
    vi.mocked(confirmRegistrationRequest).mockRejectedValue(new ApiError(409, 'Already registered'))
    renderPage(<PendingRegistrations />)

    await user.click(await screen.findByRole('button', { name: /and add to the queue of/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Already registered')
    expect(bookAppointment).not.toHaveBeenCalled()
  })

  it('links to the existing patient when the person is already registered, and can dismiss', async () => {
    const user = userEvent.setup()
    vi.mocked(listRegistrationRequests).mockResolvedValue([asha])
    vi.mocked(confirmRegistrationRequest).mockRejectedValue(
      new ApiError(409, 'A patient with these details is already registered: Asha Synthetic (P-000001)', {
        code: 'DUPLICATE_PATIENT',
        existingPatient: { id: 'p1', patientCode: 'P-000001', fullName: 'Asha Synthetic' },
      }),
    )
    vi.mocked(rejectRegistrationRequest).mockResolvedValue()
    renderPage(<PendingRegistrations />)

    await user.click(await screen.findByRole('button', { name: 'Confirm Asha Synthetic' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('already registered')
    expect(screen.getByRole('link', { name: 'Open P-000001' })).toHaveAttribute('href', '/patients/p1')

    await user.click(screen.getByRole('button', { name: 'Dismiss Asha Synthetic' }))
    await waitFor(() => expect(rejectRegistrationRequest).toHaveBeenCalledWith('req-1'))
  })
})
