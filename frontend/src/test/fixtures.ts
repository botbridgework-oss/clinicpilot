import type { Appointment, Doctor } from '@/services/appointments'
import type { Page, Patient } from '@/services/patients'

/** Synthetic patients for tests. Phone numbers use the unreachable 00000 range. */
export function makePatient(overrides: Partial<Patient> = {}): Patient {
  return {
    id: 'a0000000-0002-4000-8000-000000000001',
    patientCode: 'P-000001',
    fullName: 'Asha Synthetic',
    phone: '+910000000111',
    dateOfBirth: '1990-05-17',
    dobEstimated: false,
    ageYears: 36,
    gender: 'FEMALE',
    address: '4 Placeholder Road',
    city: 'Pune',
    pincode: '411002',
    bloodGroup: 'AB+',
    allergies: 'Penicillin',
    medicalNotes: null,
    whatsappOptIn: true,
    createdAt: '2026-12-01T05:30:00Z',
    updatedAt: '2026-12-01T05:30:00Z',
    version: 0,
    ...overrides,
  }
}

export function makePage(items: Patient[], overrides: Partial<Page<Patient>> = {}): Page<Patient> {
  return {
    items,
    page: 0,
    size: 20,
    totalItems: items.length,
    totalPages: items.length === 0 ? 0 : 1,
    ...overrides,
  }
}

export const DOCTOR_ALPHA: Doctor = {
  id: 'a0000000-0001-4000-8000-000000000001',
  fullName: 'Dr. Test Alpha',
  specialization: 'General Physician',
  qualification: 'MBBS, MD',
  registrationNo: 'SYN-MH-0001',
}

export const DOCTOR_ALPHA_TWO: Doctor = {
  id: 'a0000000-0001-4000-8000-000000000003',
  fullName: 'Dr. Test Alpha Two',
  specialization: null,
  qualification: null,
  registrationNo: null,
}

let appointmentCounter = 0

/** A synthetic appointment. Pass `appointmentDate` for anything date-sensitive. */
export function makeAppointment(overrides: Partial<Appointment> = {}): Appointment {
  appointmentCounter += 1
  return {
    id: `a0000000-0003-4000-8000-${String(appointmentCounter).padStart(12, '0')}`,
    appointmentDate: '2027-03-15',
    slotTime: '10:15:00',
    type: 'SCHEDULED',
    status: 'BOOKED',
    source: 'RECEPTION',
    tokenNumber: null,
    reason: null,
    cancelReason: null,
    followUpDate: null,
    billedAmount: null,
    patient: {
      id: 'a0000000-0002-4000-8000-000000000001',
      patientCode: 'P-000001',
      fullName: 'Asha Synthetic',
      phone: '+910000000111',
    },
    doctor: { id: DOCTOR_ALPHA.id, fullName: DOCTOR_ALPHA.fullName },
    checkedInAt: null,
    startedAt: null,
    completedAt: null,
    cancelledAt: null,
    createdAt: '2027-03-14T05:30:00Z',
    version: 0,
    ...overrides,
  }
}

export function patientRef(fullName: string, patientCode: string, phone: string): Appointment['patient'] {
  return { id: `patient-${patientCode}`, patientCode, fullName, phone }
}
