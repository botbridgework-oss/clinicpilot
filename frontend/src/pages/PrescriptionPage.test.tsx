import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import {
  draftProblem,
  emptyRow,
  isDirty,
  toContent,
  toDraftForm,
} from '@/components/prescriptions/prescriptionDraft'
import { COMMON_MEDICINES } from '@/components/prescriptions/commonMedicines'
import { buildMedicineOptions, searchMedicines } from '@/components/prescriptions/medicineSearch'
import { PrescriptionPage, VisitPrescriptionPage } from '@/pages/PrescriptionPage'
import { ApiError } from '@/services/http'
import { listMedicineNames } from '@/services/medicines'
import {
  createPrescription,
  discardPrescription,
  fetchPrescriptionPdfUrl,
  getPrescription,
  getVisitPrescription,
  savePrescription,
  signPrescription,
  type Prescription,
} from '@/services/prescriptions'
import { renderPage } from '@/test/render'

vi.mock('@/services/medicines', () => ({ listMedicineNames: vi.fn() }))
vi.mock('@/services/prescriptions', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/prescriptions')>()),
  createPrescription: vi.fn(),
  discardPrescription: vi.fn(),
  fetchPrescriptionPdfUrl: vi.fn(),
  getPrescription: vi.fn(),
  getVisitPrescription: vi.fn(),
  savePrescription: vi.fn(),
  signPrescription: vi.fn(),
}))

const medicinesMock = vi.mocked(listMedicineNames)
const createMock = vi.mocked(createPrescription)
const discardMock = vi.mocked(discardPrescription)
const pdfMock = vi.mocked(fetchPrescriptionPdfUrl)
const getMock = vi.mocked(getPrescription)
const visitMock = vi.mocked(getVisitPrescription)
const saveMock = vi.mocked(savePrescription)
const signMock = vi.mocked(signPrescription)

/** A synthetic prescription. Medicine lines are test data, not clinical guidance. */
function prescription(overrides: Partial<Prescription> = {}): Prescription {
  return {
    id: 'rx-1',
    status: 'DRAFT',
    appointmentId: 'visit-1',
    visitDate: '2027-03-15',
    patient: { id: 'patient-asha', patientCode: 'P-000001', fullName: 'Asha Synthetic', ageYears: 36, gender: 'FEMALE' },
    doctor: { id: 'doctor-1', fullName: 'Dr. Test Alpha', qualification: 'MBBS, MD', registrationNo: 'SYN-MH-0001' },
    vitals: { bloodPressure: null, pulse: null, temperature: null, weight: null },
    complaints: null,
    diagnosis: null,
    advice: null,
    followUpDate: null,
    followUpInstructions: null,
    followUpReminderDays: null,
    items: [],
    signedAt: null,
    createdAt: '2027-03-15T04:40:00Z',
    updatedAt: '2027-03-15T04:40:00Z',
    version: 0,
    canEdit: true,
    ...overrides,
  }
}

const filled = prescription({
  version: 3,
  vitals: { bloodPressure: '120/80', pulse: '72', temperature: null, weight: null },
  complaints: 'Fever and body ache since last night',
  diagnosis: 'Viral fever',
  advice: 'Rest and plenty of fluids.',
  followUpDate: '2027-03-22',
  followUpInstructions: 'Bring the blood test report.',
  followUpReminderDays: 2,
  items: [
    { medicineName: 'Synthetic Medicine 1', dosage: '500 mg', frequency: '1-0-1', duration: '5 days', instructions: 'After food' },
    { medicineName: 'Synthetic Medicine 2', dosage: '10 ml', frequency: '0-0-1', duration: '3 days', instructions: null },
  ],
})

const signed = { ...filled, status: 'FINALIZED' as const, signedAt: '2027-03-15T05:12:00Z', version: 4, canEdit: false }

function renderEditor() {
  return renderPage(<PrescriptionPage />, { route: '/prescriptions/rx-1', path: '/prescriptions/:id' })
}

function renderVisit() {
  return renderPage(<VisitPrescriptionPage />, {
    route: '/appointments/visit-1/prescription',
    path: '/appointments/:appointmentId/prescription',
  })
}

function medicine(n: number) {
  return within(screen.getByRole('group', { name: `Medicine ${n}` }))
}

beforeEach(() => {
  for (const mock of [createMock, discardMock, pdfMock, getMock, visitMock, saveMock, signMock]) mock.mockReset()
  pdfMock.mockResolvedValue('blob:synthetic-pdf')
  medicinesMock.mockReset()
  medicinesMock.mockResolvedValue([])
})

describe('medicine name suggestions', () => {
  const names = () => screen.getAllByRole('option').map((option) => option.textContent)

  it('lists matches from the first letter, the clinic\'s own first, with no request per key', async () => {
    getMock.mockResolvedValue(prescription())
    medicinesMock.mockResolvedValue(['Pzz Synthetic Brand', 'Another Synthetic'])
    const user = userEvent.setup()
    renderEditor()

    await user.type(await screen.findByLabelText('Medicine'), 'p')
    await waitFor(() => expect(names()[0]).toBe('Pzz Synthetic Brand'))
    expect(names().length).toBeGreaterThan(8)

    await user.type(screen.getByLabelText('Medicine'), 'arac')
    expect(names()[0]).toBe('Paracetamol')
    expect(medicinesMock).toHaveBeenCalledTimes(1)
  })

  it('fills only the name when one is picked, then moves to the dosage', async () => {
    getMock.mockResolvedValue(prescription())
    const user = userEvent.setup()
    renderEditor()

    await user.type(await screen.findByLabelText('Medicine'), 'parac')
    await user.keyboard('{ArrowDown}{Enter}')

    expect(screen.getByLabelText('Medicine')).toHaveValue('Paracetamol')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Dosage')).toHaveFocus()
    for (const field of ['Dosage', 'Frequency', 'Duration', 'Instructions']) {
      expect(screen.getByLabelText(field)).toHaveValue('')
    }
  })

  it('can be picked with the mouse', async () => {
    getMock.mockResolvedValue(prescription())
    const user = userEvent.setup()
    renderEditor()

    await user.type(await screen.findByLabelText('Medicine'), 'cetir')
    await user.click(screen.getByRole('option', { name: 'Cetirizine' }))

    expect(screen.getByLabelText('Medicine')).toHaveValue('Cetirizine')
  })

  it('never replaces what was typed unless a suggestion is chosen, and survives a failed load', async () => {
    getMock.mockResolvedValue(prescription())
    medicinesMock.mockRejectedValue(new ApiError(500, 'Failed'))
    const user = userEvent.setup()
    renderEditor()

    await user.type(await screen.findByLabelText('Medicine'), 'parac')
    expect(names()).toContain('Paracetamol')
    await user.keyboard('{Enter}')
    await user.tab()

    expect(screen.getByLabelText('Medicine')).toHaveValue('parac')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  })

  it('lists every match, drawing more rows as the doctor scrolls', async () => {
    const own = Array.from({ length: 120 }, (_, i) => `Zqx Synthetic ${i}`)
    getMock.mockResolvedValue(prescription())
    medicinesMock.mockResolvedValue(own)
    const user = userEvent.setup()
    renderEditor()

    await user.type(await screen.findByLabelText('Medicine'), 'zqx')
    await waitFor(() => expect(names()).toHaveLength(50))
    fireEvent.scroll(screen.getByRole('listbox'))
    fireEvent.scroll(screen.getByRole('listbox'))
    expect(names()).toEqual(own)
  })

  it('reaches the last match with the arrow keys', async () => {
    getMock.mockResolvedValue(prescription())
    medicinesMock.mockResolvedValue(Array.from({ length: 120 }, (_, i) => `Zqx Synthetic ${i}`))
    const user = userEvent.setup()
    renderEditor()

    await user.type(await screen.findByLabelText('Medicine'), 'zqx')
    await screen.findAllByRole('option')
    await user.keyboard('{ArrowUp}{Enter}')
    expect(screen.getByLabelText('Medicine')).toHaveValue('Zqx Synthetic 119')
  })

  it('has no repeated names in the built-in list', () => {
    const keys = COMMON_MEDICINES.map((name) => name.trim().toLowerCase())
    expect(new Set(keys).size).toBe(keys.length)
    expect(searchMedicines(buildMedicineOptions([]), 'crocin')).toEqual(['Crocin'])
  })

  it('searches thousands of names well within one frame', () => {
    const options = buildMedicineOptions(Array.from({ length: 2000 }, (_, i) => `Synthetic Medicine ${i}`))
    const started = performance.now()
    for (let i = 0; i < 100; i++) searchMedicines(options, 'cin')
    const average = (performance.now() - started) / 100
    console.info(`medicine search: ${average.toFixed(3)} ms per key press`)
    expect(average).toBeLessThan(16)
  })
})

describe('starting a prescription for a visit', () => {
  it('lets the doctor of the visit start one and opens the editor', async () => {
    visitMock.mockResolvedValue({ appointmentId: 'visit-1', prescription: null, canCreate: true, cannotCreateReason: null })
    createMock.mockResolvedValue(prescription())
    const user = userEvent.setup()

    renderVisit()
    await user.click(await screen.findByRole('button', { name: 'Start prescription' }))

    await waitFor(() => expect(createMock).toHaveBeenCalledWith('visit-1'))
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/prescriptions/rx-1'))
  })

  it('explains why someone else cannot start one, and offers no button', async () => {
    visitMock.mockResolvedValue({
      appointmentId: 'visit-1',
      prescription: null,
      canCreate: false,
      cannotCreateReason: 'Only a doctor can write a prescription.',
    })

    renderVisit()

    expect(await screen.findByText('Only a doctor can write a prescription.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Start prescription' })).not.toBeInTheDocument()
  })

  it('goes straight to the prescription when the visit already has one', async () => {
    visitMock.mockResolvedValue({ appointmentId: 'visit-1', prescription: signed, canCreate: false, cannotCreateReason: null })

    renderVisit()

    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/prescriptions/rx-1'))
  })

  it('shows not found for a visit outside the clinic', async () => {
    visitMock.mockRejectedValue(new ApiError(404, 'Appointment not found'))

    renderVisit()

    expect(await screen.findByRole('heading', { name: 'Visit not found' })).toBeInTheDocument()
  })
})

describe('writing a prescription', () => {
  it('shows who it is for and starts with empty fields: nothing is pre-filled or suggested before typing', async () => {
    getMock.mockResolvedValue(prescription())

    renderEditor()

    expect(await screen.findByRole('link', { name: 'Asha Synthetic' })).toHaveAttribute('href', '/patients/patient-asha')
    expect(screen.getByText('P-000001 · 36 yrs · Female')).toBeInTheDocument()
    expect(screen.getByText('Reg. No. SYN-MH-0001')).toBeInTheDocument()
    expect(screen.getByText('Draft, not signed')).toBeInTheDocument()
    for (const field of ['Medicine', 'Dosage', 'Frequency', 'Duration', 'Instructions']) {
      expect(medicine(1).getByLabelText(field)).toHaveValue('')
    }
    expect(screen.getByLabelText(/^Diagnosis/)).toHaveValue('')
    // Medicines are listed only once the doctor starts typing a name.
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save draft' })).toBeDisabled()
  })

  it('saves diagnosis, notes, vitals and several medicines exactly as typed', async () => {
    getMock.mockResolvedValue(prescription())
    saveMock.mockResolvedValue({ ...filled, version: 1 })
    const user = userEvent.setup()

    renderEditor()
    await user.type(await screen.findByLabelText('Blood pressure'), '120/80')
    await user.type(screen.getByLabelText('Complaints and clinical notes'), 'Fever since last night')
    await user.type(screen.getByLabelText(/^Diagnosis/), ' Viral fever ')
    await user.type(medicine(1).getByLabelText('Medicine'), 'Synthetic Medicine 1')
    await user.type(medicine(1).getByLabelText('Dosage'), '500 mg')
    await user.type(medicine(1).getByLabelText('Frequency'), '1-0-1')
    await user.type(medicine(1).getByLabelText('Duration'), '5 days')
    await user.type(medicine(1).getByLabelText('Instructions'), 'After food')

    await user.click(screen.getByRole('button', { name: 'Add medicine' }))
    await user.type(medicine(2).getByLabelText('Medicine'), 'Synthetic Medicine 2')
    await user.type(medicine(2).getByLabelText('Dosage'), '10 ml')
    // A third row left untouched is not sent.
    await user.click(screen.getByRole('button', { name: 'Add medicine' }))

    await user.click(screen.getByRole('button', { name: 'Save draft' }))

    await waitFor(() => expect(saveMock).toHaveBeenCalledTimes(1))
    expect(saveMock.mock.calls[0]).toEqual([
      'rx-1',
      {
        version: 0,
        vitals: { bloodPressure: '120/80', pulse: null, temperature: null, weight: null },
        complaints: 'Fever since last night',
        diagnosis: 'Viral fever',
        advice: null,
        followUpDate: null,
        followUpInstructions: null,
        followUpReminderDays: null,
        items: [
          { medicineName: 'Synthetic Medicine 1', dosage: '500 mg', frequency: '1-0-1', duration: '5 days', instructions: 'After food' },
          { medicineName: 'Synthetic Medicine 2', dosage: '10 ml', frequency: null, duration: null, instructions: null },
        ],
      },
    ])
    // Types several whole medicines; slow when the machine is busy.
  }, 15_000)

  it('loads a saved draft for further editing and removes a medicine', async () => {
    getMock.mockResolvedValue(filled)
    saveMock.mockResolvedValue({ ...filled, version: 4, items: [filled.items[1]] })
    const user = userEvent.setup()

    renderEditor()

    expect(await screen.findByLabelText(/^Diagnosis/)).toHaveValue('Viral fever')
    expect(medicine(2).getByLabelText('Medicine')).toHaveValue('Synthetic Medicine 2')
    expect(screen.getByLabelText('Follow-up date')).toHaveValue('2027-03-22')

    await user.click(screen.getByRole('button', { name: 'Remove medicine 1' }))
    await user.click(screen.getByRole('button', { name: 'Save draft' }))

    await waitFor(() => expect(saveMock).toHaveBeenCalledTimes(1))
    expect(saveMock.mock.calls[0][1].version).toBe(3)
    expect(saveMock.mock.calls[0][1].items.map((item) => item.medicineName)).toEqual(['Synthetic Medicine 2'])
  })

  it('shows the follow-up date, instructions and reminder only when a follow-up is required', async () => {
    getMock.mockResolvedValue(prescription())
    saveMock.mockImplementation(async (_id, content) => prescription({ ...content, version: 1 }))
    const user = userEvent.setup()

    renderEditor()

    expect(await screen.findByRole('radio', { name: 'No' })).toBeChecked()
    expect(screen.queryByLabelText('Follow-up date')).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/Follow-up instructions/)).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Remind the patient')).not.toBeInTheDocument()

    await user.click(screen.getByRole('radio', { name: 'Yes' }))
    expect(screen.getByLabelText('Remind the patient')).toHaveValue('1')

    // Required, but no date yet: nothing is sent.
    await user.type(screen.getByLabelText(/Follow-up instructions/), 'Bring the blood test report.')
    await user.click(screen.getByRole('button', { name: 'Save draft' }))
    expect(await screen.findByText(/Choose the follow-up date/)).toBeInTheDocument()
    expect(saveMock).not.toHaveBeenCalled()

    fireEvent.change(screen.getByLabelText('Follow-up date'), { target: { value: '2027-03-22' } })
    await user.selectOptions(screen.getByLabelText('Remind the patient'), '2')
    await user.click(screen.getByRole('button', { name: 'Save draft' }))

    await waitFor(() => expect(saveMock).toHaveBeenCalledTimes(1))
    expect(saveMock.mock.calls[0][1]).toMatchObject({
      followUpDate: '2027-03-22',
      followUpInstructions: 'Bring the blood test report.',
      followUpReminderDays: 2,
    })
  })

  it('loads the saved follow-up details and clears them when the follow-up is set to No', async () => {
    getMock.mockResolvedValue(filled)
    saveMock.mockResolvedValue({ ...filled, version: 4, followUpDate: null })
    const user = userEvent.setup()

    renderEditor()

    expect(await screen.findByRole('radio', { name: 'Yes' })).toBeChecked()
    expect(screen.getByLabelText(/Follow-up instructions/)).toHaveValue('Bring the blood test report.')
    expect(screen.getByLabelText('Remind the patient')).toHaveValue('2')

    await user.click(screen.getByRole('radio', { name: 'No' }))
    await user.click(screen.getByRole('button', { name: 'Save draft' }))

    await waitFor(() => expect(saveMock).toHaveBeenCalledTimes(1))
    expect(saveMock.mock.calls[0][1]).toMatchObject({
      followUpDate: null,
      followUpInstructions: null,
      followUpReminderDays: null,
    })
  })

  it('will not save a medicine row that has details but no name', async () => {
    getMock.mockResolvedValue(prescription())
    const user = userEvent.setup()

    renderEditor()
    await screen.findByRole('group', { name: 'Medicine 1' })
    await user.type(medicine(1).getByLabelText('Dosage'), '500 mg')
    await user.click(screen.getByRole('button', { name: 'Save draft' }))

    expect(screen.getByRole('alert')).toHaveTextContent('Medicine 1 has details but no name.')
    expect(saveMock).not.toHaveBeenCalled()
  })

  it('reports a save refused because the draft changed in another window', async () => {
    getMock.mockResolvedValue(filled)
    saveMock.mockRejectedValue(
      new ApiError(409, 'This prescription was changed in another window. Reload it and try again.', { code: 'STALE' }),
    )
    const user = userEvent.setup()

    renderEditor()
    await user.type(await screen.findByLabelText('Advice'), ' More.')
    await user.click(screen.getByRole('button', { name: 'Save draft' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('changed in another window')
    // What the doctor typed is still there.
    expect(screen.getByLabelText('Advice')).toHaveValue('Rest and plenty of fluids. More.')
  })
})

describe('signing', () => {
  it('asks for confirmation, saves pending changes, then signs the saved version', async () => {
    getMock.mockResolvedValue(filled)
    saveMock.mockResolvedValue({ ...filled, advice: 'Rest.', version: 4 })
    signMock.mockImplementation(async () => {
      getMock.mockResolvedValue(signed)
      return signed
    })
    const user = userEvent.setup()

    renderEditor()
    const advice = await screen.findByLabelText('Advice')
    await user.clear(advice)
    await user.type(advice, 'Rest.')
    await user.click(screen.getByRole('button', { name: 'Sign prescription' }))

    const dialog = screen.getByRole('alertdialog', { name: 'Sign this prescription?' })
    expect(dialog).toHaveTextContent('You are signing as Dr. Test Alpha. Once signed it cannot be edited or discarded.')
    expect(signMock).not.toHaveBeenCalled()

    await user.click(within(dialog).getByRole('button', { name: 'Sign prescription' }))

    await waitFor(() => expect(signMock).toHaveBeenCalledWith('rx-1', 4))
    expect(saveMock).toHaveBeenCalledTimes(1)
    // The page becomes the read-only signed view.
    expect(await screen.findByText('Signed')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save draft' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/^Diagnosis/)).not.toBeInTheDocument()
  })

  it('does nothing when the doctor chooses to keep editing', async () => {
    getMock.mockResolvedValue(filled)
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'Sign prescription' }))
    await user.click(screen.getByRole('button', { name: 'Keep editing' }))

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(signMock).not.toHaveBeenCalled()
    expect(saveMock).not.toHaveBeenCalled()
  })

  it('lists every missing field when the server refuses to sign, and stays a draft', async () => {
    getMock.mockResolvedValue(prescription({ version: 2, items: [{ medicineName: 'Synthetic Medicine 1', dosage: null, frequency: null, duration: null, instructions: null }] }))
    signMock.mockRejectedValue(
      new ApiError(400, 'The prescription is not complete enough to sign', {
        fieldErrors: [
          { field: 'diagnosis', message: 'Enter the diagnosis before signing' },
          { field: 'items[0].dosage', message: 'Enter the dosage for Synthetic Medicine 1' },
          { field: 'items[0].frequency', message: 'Enter the frequency for Synthetic Medicine 1' },
          { field: 'items[0].duration', message: 'Enter the duration for Synthetic Medicine 1' },
        ],
      }),
    )
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'Sign prescription' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Sign prescription' }))

    const alert = await screen.findByRole('alert')
    expect(within(alert).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Enter the diagnosis before signing',
      'Enter the dosage for Synthetic Medicine 1',
      'Enter the frequency for Synthetic Medicine 1',
      'Enter the duration for Synthetic Medicine 1',
    ])
    expect(signMock).toHaveBeenCalledWith('rx-1', 2)
    expect(screen.getByRole('button', { name: 'Save draft' })).toBeInTheDocument()
    expect(screen.getByText('Draft, not signed')).toBeInTheDocument()
  })

  it('discards a draft only after confirmation', async () => {
    getMock.mockResolvedValue(filled)
    discardMock.mockResolvedValue()
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'Discard draft' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Keep draft' }))
    expect(discardMock).not.toHaveBeenCalled()

    await user.click(screen.getByRole('button', { name: 'Discard draft' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Discard draft' }))

    await waitFor(() => expect(discardMock).toHaveBeenCalledWith('rx-1'))
    await waitFor(() =>
      expect(screen.getByTestId('location')).toHaveTextContent('/appointments/visit-1/prescription'),
    )
  })
})

describe('a signed prescription', () => {
  it('is shown read-only with every medicine and who signed it', async () => {
    getMock.mockResolvedValue(signed)

    renderEditor()

    expect(await screen.findByText('Signed')).toBeInTheDocument()
    const rows = within(screen.getByRole('table')).getAllByRole('row')
    expect(rows).toHaveLength(3)
    expect(rows[1]).toHaveTextContent('1Synthetic Medicine 1500 mg1-0-15 daysAfter food')
    expect(rows[2]).toHaveTextContent('2Synthetic Medicine 210 ml0-0-13 days—')
    expect(screen.getByText('Viral fever')).toBeInTheDocument()
    expect(screen.getByText('BP: 120/80 · Pulse: 72', { exact: false })).toBeInTheDocument()
    expect(screen.getByText(/Signed electronically by Dr\. Test Alpha on /)).toBeInTheDocument()

    // Nothing on the page can change it.
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    for (const name of ['Save draft', 'Sign prescription', 'Discard draft', 'Add medicine']) {
      expect(screen.queryByRole('button', { name })).not.toBeInTheDocument()
    }
  })

  it("is read-only for a colleague viewing another doctor's draft", async () => {
    getMock.mockResolvedValue({ ...filled, canEdit: false })

    renderEditor()

    expect(await screen.findByText('This is a draft')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Only Dr. Test Alpha can edit or sign it.')
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Sign prescription' })).not.toBeInTheDocument()
  })

  it('shows not found when it is outside the clinic or not yet signed', async () => {
    getMock.mockRejectedValue(new ApiError(404, 'Prescription not found'))

    renderEditor()

    expect(await screen.findByRole('heading', { name: 'Prescription not found' })).toBeInTheDocument()
  })
})

describe('PDF preview and printing', () => {
  it('opens the PDF in a preview with print and download', async () => {
    getMock.mockResolvedValue(signed)
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'View and print PDF' }))

    const dialog = screen.getByRole('dialog', { name: 'Prescription' })
    const frame = await within(dialog).findByTitle('Prescription PDF')
    expect(frame).toHaveAttribute('src', 'blob:synthetic-pdf')
    expect(pdfMock).toHaveBeenCalledWith('rx-1', expect.anything())
    expect(within(dialog).getByRole('button', { name: 'Print' })).toBeEnabled()
    const download = within(dialog).getByRole('link', { name: 'Download' })
    expect(download).toHaveAttribute('href', 'blob:synthetic-pdf')
    expect(download).toHaveAttribute('download', 'prescription-P-000001-2027-03-15.pdf')
  })

  it('prints the document shown in the preview', async () => {
    getMock.mockResolvedValue(signed)
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'View and print PDF' }))
    const frame = (await screen.findByTitle('Prescription PDF')) as HTMLIFrameElement
    const print = vi.fn()
    Object.defineProperty(frame, 'contentWindow', { value: { focus: vi.fn(), print }, configurable: true })

    await user.click(screen.getByRole('button', { name: 'Print' }))

    expect(print).toHaveBeenCalledTimes(1)
  })

  it('saves a draft before previewing it, and labels the preview as not valid', async () => {
    getMock.mockResolvedValue(filled)
    saveMock.mockResolvedValue({ ...filled, advice: 'Rest.', version: 4 })
    const user = userEvent.setup()

    renderEditor()
    const advice = await screen.findByLabelText('Advice')
    await user.clear(advice)
    await user.type(advice, 'Rest.')
    await user.click(screen.getByRole('button', { name: 'Preview PDF' }))

    expect(await screen.findByRole('dialog', { name: 'Prescription preview (draft, not valid)' })).toBeInTheDocument()
    expect(saveMock).toHaveBeenCalledTimes(1)
    expect(pdfMock).toHaveBeenCalledTimes(1)
  })

  it('reports a PDF that could not be loaded and can try again', async () => {
    getMock.mockResolvedValue(signed)
    pdfMock.mockRejectedValueOnce(new ApiError(0, 'Cannot reach the server. Check your connection and try again.'))
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'View and print PDF' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The PDF could not be loaded')
    expect(screen.getByRole('button', { name: 'Print' })).toBeDisabled()

    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByTitle('Prescription PDF')).toBeInTheDocument()
  })

  it('closes the preview', async () => {
    getMock.mockResolvedValue(signed)
    const user = userEvent.setup()

    renderEditor()
    await user.click(await screen.findByRole('button', { name: 'View and print PDF' }))
    await screen.findByTitle('Prescription PDF')
    await user.click(screen.getByRole('button', { name: 'Close prescription' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})

describe('draft form rules', () => {
  it('drops untouched rows and sends blanks as null', () => {
    const form = { ...toDraftForm(prescription()), diagnosis: '  Viral fever ', rows: [emptyRow(), { ...emptyRow(), medicineName: ' Synthetic Medicine 1 ' }] }

    expect(toContent(form, 7)).toEqual({
      version: 7,
      vitals: { bloodPressure: null, pulse: null, temperature: null, weight: null },
      complaints: null,
      diagnosis: 'Viral fever',
      advice: null,
      followUpDate: null,
      followUpInstructions: null,
      followUpReminderDays: null,
      items: [{ medicineName: 'Synthetic Medicine 1', dosage: null, frequency: null, duration: null, instructions: null }],
    })
  })

  it('flags a row with details and no name, by its position', () => {
    const form = { ...toDraftForm(prescription()), rows: [{ ...emptyRow(), medicineName: 'Synthetic Medicine 1' }, { ...emptyRow(), duration: '3 days' }] }

    expect(draftProblem(form)).toBe('Medicine 2 has details but no name. Enter the name or remove the row.')
    expect(draftProblem(toDraftForm(filled))).toBeNull()
  })

  it('knows whether there is anything to save', () => {
    const form = toDraftForm(filled)

    expect(isDirty(form, filled)).toBe(false)
    expect(isDirty({ ...form, rows: [...form.rows, emptyRow()] }, filled)).toBe(false)
    expect(isDirty({ ...form, diagnosis: 'Viral fever ' }, filled)).toBe(false)
    expect(isDirty({ ...form, diagnosis: 'Something else' }, filled)).toBe(true)
    expect(isDirty({ ...form, rows: form.rows.slice(1) }, filled)).toBe(true)
  })
})
