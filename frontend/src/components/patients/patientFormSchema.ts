import { z } from 'zod'

import { todayIsoDate } from '@/lib/format'
import { isValidIndianMobile, toNationalNumber } from '@/lib/phone'
import { BLOOD_GROUPS, GENDERS, type BloodGroup, type Gender, type Patient, type PatientInput } from '@/services/patients'

/**
 * Validation for the patient form. Every value is what the input holds, so
 * optional fields are empty strings rather than null. The rules mirror the
 * backend, which remains the authority.
 */
export function buildPatientFormSchema(allowTestPhones = false) {
  return z.object({
    fullName: z
      .string()
      .trim()
      .min(1, 'Name is required')
      .max(120, 'Name must be at most 120 characters'),
    phone: z
      .string()
      .trim()
      .min(1, 'Mobile number is required')
      .refine((value) => value === '' || isValidIndianMobile(value, allowTestPhones), {
        message: 'Enter a valid 10-digit Indian mobile number',
      }),
    dateOfBirth: z.string().refine((value) => value === '' || value <= todayIsoDate(), {
      message: 'Date of birth cannot be in the future',
    }),
    ageYears: z
      .string()
      .trim()
      .refine((value) => value === '' || (/^[0-9]{1,3}$/.test(value) && Number(value) <= 120), {
        message: 'Age must be a whole number from 0 to 120',
      }),
    gender: z.string().refine((value) => (GENDERS as readonly string[]).includes(value), {
      message: 'Gender is required',
    }),
    bloodGroup: z.string().refine((value) => value === '' || (BLOOD_GROUPS as readonly string[]).includes(value), {
      message: 'Choose a blood group from the list',
    }),
    address: z.string().max(500, 'Address must be at most 500 characters'),
    city: z.string().max(80, 'City must be at most 80 characters'),
    pincode: z
      .string()
      .trim()
      .refine((value) => value === '' || /^[1-9][0-9]{5}$/.test(value), { message: 'PIN code must be 6 digits' }),
    allergies: z.string().max(500, 'Allergies must be at most 500 characters'),
    medicalNotes: z.string().max(2000, 'Notes must be at most 2000 characters'),
    whatsappOptIn: z.boolean(),
  })
}

export type PatientFormValues = z.infer<ReturnType<typeof buildPatientFormSchema>>

export const EMPTY_PATIENT_FORM: PatientFormValues = {
  fullName: '',
  phone: '',
  dateOfBirth: '',
  ageYears: '',
  gender: '',
  bloodGroup: '',
  address: '',
  city: '',
  pincode: '',
  allergies: '',
  medicalNotes: '',
  whatsappOptIn: false,
}

/** Pre-fills the form when editing. An estimated birth date is shown as the age it came from. */
export function toFormValues(patient: Patient): PatientFormValues {
  return {
    fullName: patient.fullName,
    phone: toNationalNumber(patient.phone),
    dateOfBirth: patient.dobEstimated ? '' : (patient.dateOfBirth ?? ''),
    ageYears: patient.dobEstimated && patient.ageYears !== null ? String(patient.ageYears) : '',
    gender: patient.gender,
    bloodGroup: patient.bloodGroup ?? '',
    address: patient.address ?? '',
    city: patient.city ?? '',
    pincode: patient.pincode ?? '',
    allergies: patient.allergies ?? '',
    medicalNotes: patient.medicalNotes ?? '',
    whatsappOptIn: patient.whatsappOptIn,
  }
}

const blankToNull = (value: string) => (value.trim() === '' ? null : value.trim())

/** Converts validated form values into the request body. A date of birth wins over an age. */
export function toPatientInput(values: PatientFormValues, version?: number): PatientInput {
  const dateOfBirth = blankToNull(values.dateOfBirth)
  return {
    fullName: values.fullName.trim(),
    phone: values.phone.trim(),
    dateOfBirth,
    ageYears: dateOfBirth === null && values.ageYears.trim() !== '' ? Number(values.ageYears) : null,
    gender: values.gender as Gender,
    bloodGroup: (blankToNull(values.bloodGroup) as BloodGroup | null) ?? null,
    address: blankToNull(values.address),
    city: blankToNull(values.city),
    pincode: blankToNull(values.pincode),
    allergies: blankToNull(values.allergies),
    medicalNotes: blankToNull(values.medicalNotes),
    whatsappOptIn: values.whatsappOptIn,
    ...(version === undefined ? {} : { version }),
  }
}
