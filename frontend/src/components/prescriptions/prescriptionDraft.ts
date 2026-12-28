import type { MedicineLine, Prescription, PrescriptionContent, Vitals } from '@/services/prescriptions'

/** A medicine row as it sits in the form: every field is the text in its input. */
export interface MedicineRow {
  key: number
  medicineName: string
  dosage: string
  frequency: string
  duration: string
  instructions: string
}

/** The editor's working copy of a draft. */
export interface DraftForm {
  bloodPressure: string
  pulse: string
  temperature: string
  weight: string
  complaints: string
  diagnosis: string
  advice: string
  followUpDate: string
  rows: MedicineRow[]
}

let nextKey = 1

/** A new, empty medicine row. Nothing is pre-filled: the doctor types every value. */
export function emptyRow(): MedicineRow {
  return { key: nextKey++, medicineName: '', dosage: '', frequency: '', duration: '', instructions: '' }
}

export function toDraftForm(prescription: Prescription): DraftForm {
  return {
    bloodPressure: prescription.vitals.bloodPressure ?? '',
    pulse: prescription.vitals.pulse ?? '',
    temperature: prescription.vitals.temperature ?? '',
    weight: prescription.vitals.weight ?? '',
    complaints: prescription.complaints ?? '',
    diagnosis: prescription.diagnosis ?? '',
    advice: prescription.advice ?? '',
    followUpDate: prescription.followUpDate ?? '',
    rows: prescription.items.map((item) => ({
      key: nextKey++,
      medicineName: item.medicineName,
      dosage: item.dosage ?? '',
      frequency: item.frequency ?? '',
      duration: item.duration ?? '',
      instructions: item.instructions ?? '',
    })),
  }
}

const blankToNull = (value: string) => (value.trim() === '' ? null : value.trim())

function isBlankRow(row: MedicineRow): boolean {
  return [row.medicineName, row.dosage, row.frequency, row.duration, row.instructions].every(
    (value) => value.trim() === '',
  )
}

/**
 * A problem that stops a draft being saved, or null. Completeness (dosage,
 * frequency, duration, diagnosis) is not required to save; the server checks
 * it when the doctor signs.
 */
export function draftProblem(form: DraftForm): string | null {
  const unnamed = form.rows.findIndex((row) => !isBlankRow(row) && row.medicineName.trim() === '')
  if (unnamed >= 0) return `Medicine ${unnamed + 1} has details but no name. Enter the name or remove the row.`
  return null
}

/** The request body for saving. Rows left completely empty are dropped. */
export function toContent(form: DraftForm, version: number): PrescriptionContent {
  const vitals: Vitals = {
    bloodPressure: blankToNull(form.bloodPressure),
    pulse: blankToNull(form.pulse),
    temperature: blankToNull(form.temperature),
    weight: blankToNull(form.weight),
  }
  const items: MedicineLine[] = form.rows
    .filter((row) => !isBlankRow(row))
    .map((row) => ({
      medicineName: row.medicineName.trim(),
      dosage: blankToNull(row.dosage),
      frequency: blankToNull(row.frequency),
      duration: blankToNull(row.duration),
      instructions: blankToNull(row.instructions),
    }))
  return {
    version,
    vitals,
    complaints: blankToNull(form.complaints),
    diagnosis: blankToNull(form.diagnosis),
    advice: blankToNull(form.advice),
    followUpDate: blankToNull(form.followUpDate),
    items,
  }
}

/** True when the form differs from what is saved. */
export function isDirty(form: DraftForm, saved: Prescription): boolean {
  return JSON.stringify(toContent(form, saved.version)) !== JSON.stringify(toContent(toDraftForm(saved), saved.version))
}
