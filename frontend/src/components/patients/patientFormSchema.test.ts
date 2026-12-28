import { describe, expect, it } from 'vitest'

import {
  buildPatientFormSchema,
  EMPTY_PATIENT_FORM,
  toFormValues,
  toPatientInput,
  type PatientFormValues,
} from '@/components/patients/patientFormSchema'
import { makePatient } from '@/test/fixtures'

const schema = buildPatientFormSchema(true)

const valid: PatientFormValues = {
  ...EMPTY_PATIENT_FORM,
  fullName: 'Asha Synthetic',
  phone: '0000000111',
  gender: 'FEMALE',
}

function errorsFor(values: PatientFormValues, activeSchema = schema): Record<string, string> {
  const result = activeSchema.safeParse(values)
  if (result.success) return {}
  return Object.fromEntries(result.error.issues.map((issue) => [String(issue.path[0]), issue.message]))
}

describe('patient form validation', () => {
  it('accepts the minimum required fields', () => {
    expect(errorsFor(valid)).toEqual({})
  })

  it('requires name, mobile number and gender', () => {
    expect(errorsFor(EMPTY_PATIENT_FORM)).toEqual({
      fullName: 'Name is required',
      phone: 'Mobile number is required',
      gender: 'Gender is required',
    })
  })

  it('rejects a name that is only spaces', () => {
    expect(errorsFor({ ...valid, fullName: '   ' })).toEqual({ fullName: 'Name is required' })
  })

  it.each(['12345', '5812345678', '98123abc78', '+19812345678'])('rejects mobile number %s', (phone) => {
    expect(errorsFor({ ...valid, phone })).toEqual({ phone: 'Enter a valid 10-digit Indian mobile number' })
  })

  it('rejects test-range numbers when the range is not enabled', () => {
    expect(errorsFor(valid, buildPatientFormSchema(false))).toEqual({
      phone: 'Enter a valid 10-digit Indian mobile number',
    })
    expect(errorsFor({ ...valid, phone: '98123 45678' }, buildPatientFormSchema(false))).toEqual({})
  })

  it('rejects a future date of birth', () => {
    expect(errorsFor({ ...valid, dateOfBirth: '2999-01-01' })).toEqual({
      dateOfBirth: 'Date of birth cannot be in the future',
    })
  })

  it.each(['121', '-1', 'abc', '3.5'])('rejects age %s', (ageYears) => {
    expect(errorsFor({ ...valid, ageYears })).toEqual({ ageYears: 'Age must be a whole number from 0 to 120' })
  })

  it.each(['0', '45', '120'])('accepts age %s', (ageYears) => {
    expect(errorsFor({ ...valid, ageYears })).toEqual({})
  })

  it.each(['41100', '4110011', '011001', 'abcdef'])('rejects PIN code %s', (pincode) => {
    expect(errorsFor({ ...valid, pincode })).toEqual({ pincode: 'PIN code must be 6 digits' })
  })
})

describe('toPatientInput', () => {
  it('sends blanks as null and trims text', () => {
    expect(toPatientInput({ ...valid, fullName: '  Asha Synthetic ', city: '  ' })).toEqual({
      fullName: 'Asha Synthetic',
      phone: '0000000111',
      dateOfBirth: null,
      ageYears: null,
      gender: 'FEMALE',
      bloodGroup: null,
      address: null,
      city: null,
      pincode: null,
      allergies: null,
      medicalNotes: null,
      whatsappOptIn: false,
    })
  })

  it('sends the age only when there is no date of birth', () => {
    expect(toPatientInput({ ...valid, ageYears: '40' })).toMatchObject({ dateOfBirth: null, ageYears: 40 })
    expect(toPatientInput({ ...valid, dateOfBirth: '1990-05-17', ageYears: '40' })).toMatchObject({
      dateOfBirth: '1990-05-17',
      ageYears: null,
    })
  })

  it('includes the version when updating', () => {
    expect(toPatientInput(valid, 3)).toMatchObject({ version: 3 })
    expect(toPatientInput(valid)).not.toHaveProperty('version')
  })
})

describe('toFormValues', () => {
  it('pre-fills the form from a patient', () => {
    expect(toFormValues(makePatient())).toMatchObject({
      fullName: 'Asha Synthetic',
      phone: '0000000111',
      dateOfBirth: '1990-05-17',
      ageYears: '',
      gender: 'FEMALE',
      bloodGroup: 'AB+',
      medicalNotes: '',
      whatsappOptIn: true,
    })
  })

  it('shows an estimated birth date as the age it came from', () => {
    const values = toFormValues(makePatient({ dateOfBirth: '1986-12-27', dobEstimated: true, ageYears: 40 }))
    expect(values).toMatchObject({ dateOfBirth: '', ageYears: '40' })
  })
})
