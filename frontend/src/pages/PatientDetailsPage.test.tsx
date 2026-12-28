import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { PatientDetailsPage } from '@/pages/PatientDetailsPage'
import { ApiError } from '@/services/http'
import { getPatient } from '@/services/patients'
import { listPrescriptionHistory } from '@/services/prescriptions'
import { makePatient } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/patients', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/patients')>()),
  getPatient: vi.fn(),
}))

vi.mock('@/services/prescriptions', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/prescriptions')>()),
  listPrescriptionHistory: vi.fn(),
}))

const getPatientMock = vi.mocked(getPatient)
const historyMock = vi.mocked(listPrescriptionHistory)
const patient = makePatient()

function renderDetails() {
  return renderPage(<PatientDetailsPage />, { route: `/patients/${patient.id}`, path: '/patients/:id' })
}

beforeEach(() => {
  getPatientMock.mockReset()
  historyMock.mockReset()
  historyMock.mockResolvedValue([])
})

describe('PatientDetailsPage', () => {
  it('shows a loading state, then the patient', async () => {
    let resolve: (value: typeof patient) => void = () => {}
    getPatientMock.mockReturnValue(new Promise((done) => (resolve = done)))

    renderDetails()

    expect(screen.getByRole('status', { name: 'Loading patient' })).toBeInTheDocument()

    resolve(patient)

    expect(await screen.findByRole('heading', { level: 1, name: 'Asha Synthetic' })).toBeInTheDocument()
    expect(getPatientMock).toHaveBeenCalledWith(patient.id, expect.anything())
    expect(screen.getByText('P-000001')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '+91 00000 00111' })).toHaveAttribute('href', 'tel:+910000000111')
    expect(screen.getByText('17 May 1990')).toBeInTheDocument()
    expect(screen.getByText('AB+')).toBeInTheDocument()
    expect(screen.getByText('Penicillin')).toBeInTheDocument()
    expect(screen.getByText('4 Placeholder Road, Pune, 411002')).toBeInTheDocument()
    expect(screen.getByText('WhatsApp reminders on')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Edit' })).toHaveAttribute('href', `/patients/${patient.id}/edit`)
  })

  it('marks fields that were never filled in', async () => {
    getPatientMock.mockResolvedValue(
      makePatient({
        dateOfBirth: null,
        ageYears: null,
        bloodGroup: null,
        allergies: null,
        address: null,
        city: null,
        pincode: null,
        whatsappOptIn: false,
      }),
    )

    renderDetails()

    await screen.findByRole('heading', { level: 1, name: 'Asha Synthetic' })
    expect(screen.getAllByText('Not recorded').length).toBeGreaterThanOrEqual(5)
    expect(screen.getByText('WhatsApp reminders off')).toBeInTheDocument()
  })

  it('says when the age is an estimate', async () => {
    getPatientMock.mockResolvedValue(makePatient({ dateOfBirth: '1986-12-27', dobEstimated: true, ageYears: 40 }))

    renderDetails()

    expect(await screen.findByText('Not recorded (about 40 years old)')).toBeInTheDocument()
  })

  it('lists the prescription history with links, newest first as the server returns it', async () => {
    getPatientMock.mockResolvedValue(patient)
    historyMock.mockResolvedValue([
      { id: 'rx-2', status: 'DRAFT', appointmentId: 'visit-2', visitDate: '2027-03-15', doctorName: 'Dr. Test Alpha', diagnosis: null, medicineCount: 0, signedAt: null },
      { id: 'rx-1', status: 'FINALIZED', appointmentId: 'visit-1', visitDate: '2027-03-01', doctorName: 'Dr. Test Alpha', diagnosis: 'Viral fever', medicineCount: 2, signedAt: '2027-03-01T05:12:00Z' },
    ])

    renderDetails()

    const signedLink = await screen.findByRole('link', { name: /Viral fever/ })
    expect(signedLink).toHaveAttribute('href', '/prescriptions/rx-1')
    expect(signedLink).toHaveTextContent('01 Mar 2027 · Dr. Test Alpha · 2 medicines')
    expect(signedLink).toHaveTextContent('Signed')
    const draftLink = screen.getByRole('link', { name: /No diagnosis recorded/ })
    expect(draftLink).toHaveAttribute('href', '/prescriptions/rx-2')
    expect(draftLink).toHaveTextContent('Draft')
    expect(historyMock).toHaveBeenCalledWith(patient.id, expect.anything())
  })

  it('says so when the patient has no prescriptions', async () => {
    getPatientMock.mockResolvedValue(patient)

    renderDetails()

    expect(await screen.findByText('No prescriptions yet.')).toBeInTheDocument()
  })

  it('shows not found for a patient outside the clinic', async () => {
    getPatientMock.mockRejectedValue(new ApiError(404, 'Patient not found'))

    renderDetails()

    expect(await screen.findByRole('heading', { name: 'Patient not found' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to patients' })).toHaveAttribute('href', '/patients')
  })

  it('shows an error state and loads again on retry', async () => {
    getPatientMock.mockRejectedValueOnce(new ApiError(500, 'Something went wrong. Please try again.'))
    getPatientMock.mockResolvedValueOnce(patient)
    const user = userEvent.setup()

    renderDetails()

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The patient could not be loaded')

    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Asha Synthetic' })).toBeInTheDocument()
  })
})
