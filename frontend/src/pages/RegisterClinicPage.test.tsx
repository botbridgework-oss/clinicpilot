import { fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { AuthProvider } from '@/hooks/useAuth'
import { LoginPage } from '@/pages/LoginPage'
import { RegisterClinicPage } from '@/pages/RegisterClinicPage'
import { ApiError } from '@/services/http'
import {
  createClinic,
  getSignupAvailability,
  resendSignupCode,
  startSignup,
  verifySignupCode,
} from '@/services/signup'
import { renderPage } from '@/test/render'

vi.mock('@/services/signup', () => ({
  createClinic: vi.fn(),
  getSignupAvailability: vi.fn(),
  resendSignupCode: vi.fn(),
  startSignup: vi.fn(),
  verifySignupCode: vi.fn(),
}))

const open = vi.mocked(getSignupAvailability)
const start = vi.mocked(startSignup)
const verify = vi.mocked(verifySignupCode)
const resend = vi.mocked(resendSignupCode)
const create = vi.mocked(createClinic)

function fill(values: Record<string, string>) {
  for (const [label, value] of Object.entries(values)) {
    fireEvent.change(screen.getByLabelText(label, { exact: false, selector: 'input' }), { target: { value } })
  }
}

function fillDoctor() {
  fill({ "Doctor's full name": 'Dr. Synthetic Owner', Email: 'owner@example.test', 'Mobile number': '0000000901' })
  fireEvent.change(screen.getByLabelText(/^Password/), { target: { value: 'Synthetic-Pass-1' } })
  fireEvent.change(screen.getByLabelText(/^Confirm password/), { target: { value: 'Synthetic-Pass-1' } })
}

const renderRegister = () =>
  renderPage(<AuthProvider><RegisterClinicPage /></AuthProvider>, { route: '/register-clinic', path: '/register-clinic' })

beforeEach(() => {
  window.sessionStorage.clear()
  for (const mock of [open, start, verify, resend, create]) mock.mockReset()
  open.mockResolvedValue({ open: true })
})

describe('registering a clinic', () => {
  it('goes from details, to the emailed code, to the clinic, to the dashboard', async () => {
    start.mockResolvedValue({ signupId: 'signup-1' })
    verify.mockResolvedValue({ setupToken: 'setup-1' })
    create.mockResolvedValue({
      accessToken: 'token', expiresAt: Date.now() + 60_000,
      user: { id: 'u', fullName: 'Dr. Synthetic Owner', role: 'DOCTOR', owner: true, clinicId: 'c', clinicName: 'New Clinic' },
    })
    const user = userEvent.setup()
    renderRegister()

    await screen.findByRole('button', { name: 'Continue' })
    fillDoctor()
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByText('owner@example.test')).toBeInTheDocument()

    fill({ 'Verification code': '123456' })
    await user.click(screen.getByRole('button', { name: 'Verify email' }))
    await screen.findByRole('button', { name: 'Create clinic' })
    expect(verify).toHaveBeenCalledWith('signup-1', '123456')

    await user.click(screen.getByRole('button', { name: 'Create clinic' }))
    expect(screen.getByText('PIN code must be 6 digits')).toBeInTheDocument()
    expect(create).not.toHaveBeenCalled()

    fill({
      'Clinic name': 'New Clinic', 'Clinic speciality': 'Dental', 'Clinic address': '1 Synthetic Street',
      City: 'Pune', State: 'Maharashtra', 'PIN code': '411001', 'Consultation fee': '500',
      'Clinic mobile number': '0000000900',
    })
    fireEvent.change(screen.getByLabelText('Opens'), { target: { value: '09:00' } })
    fireEvent.change(screen.getByLabelText('Closes'), { target: { value: '13:00' } })
    await user.click(screen.getByLabelText('Saturday'))
    await user.click(screen.getByRole('button', { name: 'Create clinic' }))

    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent(/^\/$/))
    const [token, clinic] = create.mock.calls[0]
    expect(token).toBe('setup-1')
    expect(clinic.sessions).toHaveLength(5)
    expect(clinic.sessions[0]).toEqual({ weekday: 1, startTime: '09:00', endTime: '13:00', slotMinutes: 15 })
    expect(window.sessionStorage.getItem('clinicpilot.signup')).toBeNull()
  })

  it('checks the form first, and shows a duplicate number under its field', async () => {
    start.mockRejectedValue(new ApiError(400, 'Invalid', {
      fieldErrors: [{ field: 'phone', message: 'This mobile number already has a login. Sign in instead.' }],
    }))
    const user = userEvent.setup()
    renderRegister()

    await user.click(await screen.findByRole('button', { name: 'Continue' }))
    expect(screen.getByText('Enter a valid email address')).toBeInTheDocument()
    expect(start).not.toHaveBeenCalled()

    fillDoctor()
    fireEvent.change(screen.getByLabelText(/^Confirm password/), { target: { value: 'different' } })
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    expect(screen.getByText('The passwords do not match')).toBeInTheDocument()

    fillDoctor()
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByText(/already has a login/)).toBeInTheDocument()
  })

  it('reports a wrong code and can send another', async () => {
    start.mockResolvedValue({ signupId: 'signup-1' })
    verify.mockRejectedValue(new ApiError(400, 'Invalid', { fieldErrors: [{ field: 'code', message: 'This code is not correct' }] }))
    resend.mockResolvedValue(undefined)
    const user = userEvent.setup()
    renderRegister()
    await screen.findByRole('button', { name: 'Continue' })
    fillDoctor()
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await screen.findByRole('button', { name: 'Verify email' })

    fill({ 'Verification code': '000000' })
    await user.click(screen.getByRole('button', { name: 'Verify email' }))
    expect(await screen.findByText('This code is not correct')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Send a new code' }))
    expect(await screen.findByText('A new code was sent.')).toBeInTheDocument()
  })

  it('resumes at the clinic after a reload, and can start again if that has expired', async () => {
    window.sessionStorage.setItem('clinicpilot.signup', 'old-token')
    create.mockRejectedValue(new ApiError(409, 'This registration has expired.', { code: 'SIGNUP_EXPIRED' }))
    const user = userEvent.setup()
    renderRegister()
    await screen.findByRole('button', { name: 'Create clinic' })
    fill({
      'Clinic name': 'New Clinic', 'Clinic speciality': 'Dental', 'Clinic address': '1 Synthetic Street',
      City: 'Pune', State: 'Maharashtra', 'PIN code': '411001', 'Consultation fee': '500',
      'Clinic mobile number': '0000000900',
    })
    fireEvent.change(screen.getByLabelText('Opens'), { target: { value: '09:00' } })
    fireEvent.change(screen.getByLabelText('Closes'), { target: { value: '13:00' } })
    await user.click(screen.getByRole('button', { name: 'Create clinic' }))
    await user.click(await screen.findByRole('button', { name: 'Start again' }))
    expect(screen.getByRole('button', { name: 'Continue' })).toBeInTheDocument()
  })

  it('says so when registration is closed', async () => {
    open.mockResolvedValue({ open: false })
    renderRegister()
    expect(await screen.findByText('Registration is not open yet')).toBeInTheDocument()
  })

  it('is offered on the login page', () => {
    renderPage(<AuthProvider><LoginPage /></AuthProvider>, { route: '/login', path: '/login' })
    expect(screen.getByRole('link', { name: 'Register Your Clinic' })).toHaveAttribute('href', '/register-clinic')
  })
})
