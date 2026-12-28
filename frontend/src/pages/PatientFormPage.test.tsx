import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { PatientEditPage, PatientRegisterPage } from '@/pages/PatientFormPage'
import { ApiError } from '@/services/http'
import { createPatient, getPatient, updatePatient } from '@/services/patients'
import { makePatient } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/patients', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/patients')>()),
  createPatient: vi.fn(),
  getPatient: vi.fn(),
  updatePatient: vi.fn(),
}))

const createPatientMock = vi.mocked(createPatient)
const getPatientMock = vi.mocked(getPatient)
const updatePatientMock = vi.mocked(updatePatient)

beforeEach(() => {
  createPatientMock.mockReset()
  getPatientMock.mockReset()
  updatePatientMock.mockReset()
})

function renderRegister() {
  return renderPage(<PatientRegisterPage />, { route: '/patients/new', path: '/patients/new' })
}

describe('PatientRegisterPage', () => {
  it('shows required-field errors and sends nothing', async () => {
    const user = userEvent.setup()
    renderRegister()

    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    expect(await screen.findByText('Name is required')).toBeInTheDocument()
    expect(screen.getByText('Mobile number is required')).toBeInTheDocument()
    expect(screen.getByText('Gender is required')).toBeInTheDocument()
    expect(screen.getByLabelText(/Full name/)).toHaveAttribute('aria-invalid', 'true')
    expect(createPatientMock).not.toHaveBeenCalled()
  })

  it('rejects an invalid mobile number before sending', async () => {
    const user = userEvent.setup()
    renderRegister()

    await user.type(screen.getByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '12345')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    expect(await screen.findByText('Enter a valid 10-digit Indian mobile number')).toBeInTheDocument()
    expect(createPatientMock).not.toHaveBeenCalled()
  })

  it('registers a patient and opens their record', async () => {
    const created = makePatient({ phone: '+919812345678' })
    createPatientMock.mockResolvedValue(created)
    const user = userEvent.setup()
    renderRegister()

    await user.type(screen.getByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '98123 45678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.type(screen.getByLabelText(/Age in years/), '36')
    await user.selectOptions(screen.getByLabelText(/Blood group/), 'AB+')
    await user.click(screen.getByLabelText(/WhatsApp reminders/))
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    await waitFor(() => expect(createPatientMock).toHaveBeenCalledTimes(1))
    expect(createPatientMock.mock.calls[0][0]).toEqual({
      fullName: 'Asha Synthetic',
      phone: '98123 45678',
      dateOfBirth: null,
      ageYears: 36,
      gender: 'FEMALE',
      bloodGroup: 'AB+',
      address: null,
      city: null,
      pincode: null,
      allergies: null,
      medicalNotes: null,
      whatsappOptIn: true,
    })
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent(`/patients/${created.id}`))
  })

  it('links to the existing record when the server reports a duplicate', async () => {
    createPatientMock.mockRejectedValue(
      new ApiError(409, 'A patient with these details is already registered', {
        code: 'DUPLICATE_PATIENT',
        existingPatient: { id: 'existing-id', patientCode: 'P-000007', fullName: 'Asha Synthetic' },
      }),
    )
    const user = userEvent.setup()
    renderRegister()

    await user.type(screen.getByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '9812345678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('This patient is already registered')
    expect(alert).toHaveTextContent('Asha Synthetic (P-000007)')
    expect(screen.getByRole('link', { name: 'Open the existing record' })).toHaveAttribute(
      'href',
      '/patients/existing-id',
    )
    // Still on the form, with what was typed intact.
    expect(screen.getByLabelText(/Full name/)).toHaveValue('Asha Synthetic')
    expect(screen.getByTestId('location')).toHaveTextContent('/patients/new')
  })

  it("shows the server's field errors on the fields", async () => {
    createPatientMock.mockRejectedValue(
      new ApiError(400, 'One or more fields are invalid', {
        fieldErrors: [{ field: 'phone', message: 'Enter a valid 10-digit Indian mobile number' }],
      }),
    )
    const user = userEvent.setup()
    renderRegister()

    await user.type(screen.getByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '9812345678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    expect(await screen.findByText('Enter a valid 10-digit Indian mobile number')).toBeInTheDocument()
    expect(screen.getByLabelText(/Mobile number/)).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByRole('alert')).toHaveTextContent('Please correct the highlighted fields')
  })

  it('shows a general error when the server cannot be reached', async () => {
    createPatientMock.mockRejectedValue(new ApiError(0, 'Cannot reach the server. Check your connection and try again.'))
    const user = userEvent.setup()
    renderRegister()

    await user.type(screen.getByLabelText(/Full name/), 'Asha Synthetic')
    await user.type(screen.getByLabelText(/Mobile number/), '9812345678')
    await user.selectOptions(screen.getByLabelText(/Gender/), 'FEMALE')
    await user.click(screen.getByRole('button', { name: 'Register patient' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The patient could not be saved')
    expect(alert).toHaveTextContent('Cannot reach the server')
    expect(screen.getByRole('button', { name: 'Register patient' })).toBeEnabled()
  })
})

describe('PatientEditPage', () => {
  const patient = makePatient({ phone: '+919812345678', version: 4 })

  function renderEdit() {
    return renderPage(<PatientEditPage />, {
      route: `/patients/${patient.id}/edit`,
      path: '/patients/:id/edit',
    })
  }

  it('pre-fills the form and sends the version with the change', async () => {
    getPatientMock.mockResolvedValue(patient)
    updatePatientMock.mockResolvedValue({ ...patient, city: 'Nashik', version: 5 })
    const user = userEvent.setup()
    renderEdit()

    const city = await screen.findByLabelText(/City/)
    expect(screen.getByLabelText(/Full name/)).toHaveValue('Asha Synthetic')
    expect(screen.getByLabelText(/Mobile number/)).toHaveValue('9812345678')
    expect(screen.getByLabelText(/Date of birth/)).toHaveValue('1990-05-17')
    expect(screen.getByLabelText(/Age in years/)).toBeDisabled()

    await user.clear(city)
    await user.type(city, 'Nashik')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    await waitFor(() => expect(updatePatientMock).toHaveBeenCalledTimes(1))
    expect(updatePatientMock.mock.calls[0][0]).toBe(patient.id)
    expect(updatePatientMock.mock.calls[0][1]).toMatchObject({ city: 'Nashik', version: 4 })
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent(/^\/patients\/a0000000[^/]*$/))
  })

  it('shows not found for a patient outside the clinic', async () => {
    getPatientMock.mockRejectedValue(new ApiError(404, 'Patient not found'))

    renderEdit()

    expect(await screen.findByRole('heading', { name: 'Patient not found' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument()
  })
})
