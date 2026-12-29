/**
 * TEST ONLY. An in-memory stand-in for the Clinisutra backend, answering the
 * same URLs with the same JSON shapes, so the whole app can be driven
 * through its real screens in a test. It lives under src/test and is never
 * imported by application code, so it cannot reach a production build.
 *
 * It follows the server's main rules (roles, one clinic, billing limits,
 * signing) closely enough to walk a clinic day; it is not a substitute for
 * the backend's own tests. All people and numbers are synthetic.
 */
import { todayIsoDate } from '@/lib/format'

type Json = Record<string, unknown>

interface FakeUser {
  id: string
  fullName: string
  role: 'DOCTOR' | 'RECEPTIONIST'
  owner: boolean
  phone: string
  password: string
}

interface FakeAppointment extends Json {
  id: string
  appointmentDate: string
  slotTime: string | null
  status: string
  tokenNumber: number | null
  billedAmount: number | null
  patient: { id: string; patientCode: string; fullName: string; phone: string }
  doctor: { id: string; fullName: string }
}

export const FAKE_PASSWORD = 'Synthetic-Test-Password-1'
export const OWNER = { phone: '9000000001', name: 'Dr. Test Alpha' }
export const COLLEAGUE = { phone: '9000000003', name: 'Dr. Test Alpha Two' }
export const RECEPTIONIST = { phone: '9000000002', name: 'Reception Alpha' }

export function createFakeApi(options: { demoMode?: boolean } = {}) {
  const users: FakeUser[] = [
    { id: 'doctor-1', fullName: OWNER.name, role: 'DOCTOR', owner: true, phone: OWNER.phone, password: FAKE_PASSWORD },
    { id: 'doctor-2', fullName: COLLEAGUE.name, role: 'DOCTOR', owner: false, phone: COLLEAGUE.phone, password: FAKE_PASSWORD },
    { id: 'reception-1', fullName: RECEPTIONIST.name, role: 'RECEPTIONIST', owner: false, phone: RECEPTIONIST.phone, password: FAKE_PASSWORD },
  ]
  const credentials: Record<string, { qualification: string | null; specialization: string | null; registrationNo: string | null }> = {
    'doctor-1': { qualification: 'MBBS, MD', specialization: 'General Physician', registrationNo: 'SYN-MH-0001' },
    'doctor-2': { qualification: null, specialization: null, registrationNo: null },
  }
  let clinic: Json = {
    id: 'clinic-a',
    name: 'Synthetic Clinic A',
    addressLine1: '1 Synthetic Street',
    addressLine2: null,
    city: 'Pune',
    state: 'Maharashtra',
    pincode: '411001',
    phone: '+919000000100',
    email: null,
    letterheadTagline: null,
    prescriptionFooter: null,
    patientDuplicatePolicy: 'NAME_AND_PHONE',
    version: 0,
    demoMode: options.demoMode ?? false,
  }
  const patients: Json[] = []
  const appointments: FakeAppointment[] = []
  const payments: (Json & { id: string; appointmentId: string; amount: number; voided: boolean })[] = []
  const prescriptions: (Json & { id: string; appointmentId: string; status: string; version: number })[] = []
  const calls: string[] = []
  let counter = 0
  const nextId = (prefix: string) => `${prefix}-${++counter}`

  const json = (status: number, body: unknown) =>
    new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' },
    })
  const problem = (status: number, detail: string, extra: Json = {}) => json(status, { status, detail, ...extra })

  const doctorJson = (user: FakeUser) => ({ id: user.id, fullName: user.fullName, ...credentials[user.id] })
  const userInfo = (user: FakeUser) => ({
    id: user.id,
    fullName: user.fullName,
    role: user.role,
    owner: user.owner,
    clinicId: 'clinic-a',
    clinicName: clinic.name,
  })

  function billingOf(appointment: FakeAppointment) {
    const own = payments.filter((payment) => payment.appointmentId === appointment.id)
    const paid = own.filter((payment) => !payment.voided).reduce((sum, payment) => sum + payment.amount, 0)
    return {
      appointmentId: appointment.id,
      billedAmount: appointment.billedAmount,
      paidAmount: paid,
      pendingAmount: appointment.billedAmount === null ? 0 : Math.max(appointment.billedAmount - paid, 0),
      payments: own,
    }
  }

  function prescriptionJson(prescription: Json, user: FakeUser) {
    const doctor = prescription.doctor as { id: string }
    return { ...prescription, canEdit: prescription.status === 'DRAFT' && user.id === doctor.id }
  }

  async function handle(method: string, url: URL, body: Json, user: FakeUser | null): Promise<Response> {
    const path = url.pathname.replace('/api/v1', '')
    const query = url.searchParams
    const today = todayIsoDate()

    if (method === 'POST' && path === '/auth/login') {
      const phone = String(body.phone ?? '').replace(/\D/g, '').slice(-10)
      const found = users.find((candidate) => candidate.phone === phone && candidate.password === body.password)
      if (!found) return problem(401, 'Invalid mobile number or password')
      return json(200, { accessToken: `token-${found.id}`, tokenType: 'Bearer', expiresInSeconds: 3600, user: userInfo(found) })
    }
    if (!user) return json(401, undefined)

    // -- clinic and doctors
    if (path === '/clinic' && method === 'GET') return json(200, clinic)
    if (path === '/clinic' && method === 'PUT') {
      if (!user.owner) return problem(403, 'Forbidden')
      clinic = { ...clinic, ...body, phone: `+91${String(body.phone).replace(/\D/g, '').slice(-10)}`, version: Number(clinic.version) + 1 }
      return json(200, clinic)
    }
    if (path === '/doctors' && method === 'GET') {
      return json(200, users.filter((candidate) => candidate.role === 'DOCTOR').map(doctorJson))
    }
    let match = /^\/doctors\/([^/]+)\/credentials$/.exec(path)
    if (match && method === 'PUT') {
      if (!(user.role === 'DOCTOR' && (user.owner || user.id === match[1]))) return problem(403, 'Forbidden')
      credentials[match[1]] = body as (typeof credentials)[string]
      return json(200, doctorJson(users.find((candidate) => candidate.id === match![1]) as FakeUser))
    }
    match = /^\/doctors\/([^/]+)\/schedule$/.exec(path)
    if (match && method === 'GET') {
      return json(200, [1, 2, 3, 4, 5, 6, 7].map((weekday) => ({ weekday, startTime: '09:00:00', endTime: '10:00:00', slotMinutes: 15 })))
    }
    match = /^\/doctors\/([^/]+)\/slots$/.exec(path)
    if (match && method === 'GET') {
      const date = query.get('date') as string
      const taken = appointments
        .filter((a) => a.doctor.id === match![1] && a.appointmentDate === date && !['CANCELLED', 'NO_SHOW'].includes(a.status))
        .map((a) => a.slotTime)
      return json(200, {
        doctorId: match[1],
        date,
        working: true,
        slots: ['09:00:00', '09:15:00', '09:30:00', '09:45:00'].map((time) => ({ time, available: !taken.includes(time) })),
      })
    }

    // -- patients
    if (path === '/patients' && method === 'GET') {
      const q = (query.get('q') ?? '').toLowerCase()
      const found = patients.filter(
        (patient) =>
          !q ||
          String(patient.fullName).toLowerCase().includes(q) ||
          String(patient.phone).includes(q) ||
          String(patient.patientCode).toLowerCase().includes(q),
      )
      const size = Number(query.get('size') ?? 20)
      const page = Number(query.get('page') ?? 0)
      return json(200, {
        items: found.slice(page * size, page * size + size),
        page,
        size,
        totalItems: found.length,
        totalPages: Math.ceil(found.length / size),
      })
    }
    if (path === '/patients' && method === 'POST') {
      const national = String(body.phone).replace(/\D/g, '').slice(-10)
      if (patients.some((patient) => patient.phone === `+91${national}` && patient.fullName === body.fullName)) {
        const existing = patients.find((patient) => patient.phone === `+91${national}`) as Json
        return problem(409, 'A patient with these details is already registered', {
          code: 'DUPLICATE_PATIENT',
          existingPatient: { id: existing.id, patientCode: existing.patientCode, fullName: existing.fullName },
        })
      }
      const patient = {
        ...body,
        id: nextId('patient'),
        patientCode: `P-${String(patients.length + 1).padStart(6, '0')}`,
        phone: `+91${national}`,
        dobEstimated: body.dateOfBirth == null && body.ageYears != null,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        version: 0,
      }
      patients.push(patient)
      return json(201, patient)
    }
    match = /^\/patients\/([^/]+)$/.exec(path)
    if (match && method === 'GET') {
      const patient = patients.find((candidate) => candidate.id === match![1])
      return patient ? json(200, patient) : problem(404, 'Patient not found')
    }

    // -- appointments and queue
    if (path === '/appointments' && method === 'GET') {
      const from = query.get('from') ?? today
      const to = query.get('to') ?? from
      const statuses = (query.get('status') ?? '').split(',').filter(Boolean)
      return json(
        200,
        appointments.filter(
          (a) =>
            a.appointmentDate >= from &&
            a.appointmentDate <= to &&
            (!query.get('doctorId') || a.doctor.id === query.get('doctorId')) &&
            (statuses.length === 0 || statuses.includes(a.status)),
        ),
      )
    }
    if (path === '/appointments' && method === 'POST') {
      const patient = patients.find((candidate) => candidate.id === body.patientId) as Json
      const doctor = users.find((candidate) => candidate.id === body.doctorId) as FakeUser
      const walkIn = body.type === 'WALK_IN'
      const date = walkIn ? today : String(body.appointmentDate)
      if (appointments.some((a) => a.doctor.id === doctor.id && a.appointmentDate === date && a.slotTime === body.slotTime && a.slotTime !== null && !['CANCELLED', 'NO_SHOW'].includes(a.status))) {
        return problem(409, 'This time has just been booked. Please choose another.', { code: 'SLOT_TAKEN' })
      }
      const token = walkIn ? appointments.filter((a) => a.doctor.id === doctor.id && a.tokenNumber !== null).length + 1 : null
      const appointment: FakeAppointment = {
        id: nextId('visit'),
        appointmentDate: date,
        slotTime: walkIn ? null : String(body.slotTime),
        type: body.type,
        status: walkIn ? 'CHECKED_IN' : 'BOOKED',
        source: 'RECEPTION',
        tokenNumber: token,
        reason: body.reason ?? null,
        cancelReason: null,
        followUpDate: null,
        billedAmount: null,
        patient: { id: String(patient.id), patientCode: String(patient.patientCode), fullName: String(patient.fullName), phone: String(patient.phone) },
        doctor: { id: doctor.id, fullName: doctor.fullName },
        checkedInAt: walkIn ? new Date().toISOString() : null,
        startedAt: null,
        completedAt: null,
        cancelledAt: null,
        createdAt: new Date().toISOString(),
        version: 0,
      }
      appointments.push(appointment)
      return json(201, appointment)
    }
    match = /^\/appointments\/([^/]+)\/(check-in|start|complete|cancel|no-show)$/.exec(path)
    if (match && method === 'POST') {
      const appointment = appointments.find((candidate) => candidate.id === match![1])
      if (!appointment) return problem(404, 'Appointment not found')
      const next = { 'check-in': 'CHECKED_IN', start: 'IN_CONSULTATION', complete: 'COMPLETED', cancel: 'CANCELLED', 'no-show': 'NO_SHOW' }[match[2]] as string
      if (match[2] === 'check-in') {
        if (appointment.status !== 'BOOKED') return problem(409, 'Already checked in', { code: 'INVALID_STATUS' })
        appointment.tokenNumber = appointments.filter((a) => a.doctor.id === appointment.doctor.id && a.tokenNumber !== null).length + 1
        appointment.checkedInAt = new Date().toISOString()
      }
      if (match[2] === 'cancel') appointment.cancelReason = body.reason ?? null
      if (match[2] === 'complete') appointment.followUpDate = body.followUpDate ?? null
      appointment.status = next
      return json(200, appointment)
    }

    // -- billing
    match = /^\/appointments\/([^/]+)\/(billing|bill|payments)$/.exec(path)
    if (match) {
      const appointment = appointments.find((candidate) => candidate.id === match![1])
      if (!appointment) return problem(404, 'Appointment not found')
      if (match[2] === 'bill' && method === 'PUT') appointment.billedAmount = Number(body.amount)
      if (match[2] === 'payments' && method === 'POST') {
        const current = billingOf(appointment)
        if (appointment.billedAmount === null) return problem(409, 'Enter the bill amount first.', { code: 'NOT_BILLED' })
        if (Number(body.amount) > current.pendingAmount) return problem(409, 'More than is due.', { code: 'OVERPAYMENT' })
        payments.push({ id: nextId('payment'), appointmentId: appointment.id, amount: Number(body.amount), mode: body.mode, referenceNo: body.referenceNo ?? null, paidAt: new Date().toISOString(), voided: false, voidedAt: null, voidReason: null })
      }
      return json(200, billingOf(appointment))
    }

    // -- prescriptions
    if (path === '/medicines' && method === 'GET') return json(200, [])
    match = /^\/appointments\/([^/]+)\/prescription$/.exec(path)
    if (match && method === 'GET') {
      const appointment = appointments.find((candidate) => candidate.id === match![1])
      if (!appointment) return problem(404, 'Appointment not found')
      const existing = prescriptions.find((candidate) => candidate.appointmentId === appointment.id)
      if (existing && (existing.status === 'FINALIZED' || user.role === 'DOCTOR')) {
        return json(200, { appointmentId: appointment.id, prescription: prescriptionJson(existing, user), canCreate: false, cannotCreateReason: null })
      }
      const mine = user.role === 'DOCTOR' && user.id === appointment.doctor.id
      return json(200, {
        appointmentId: appointment.id,
        prescription: null,
        canCreate: mine && !existing,
        cannotCreateReason: existing ? 'The doctor has not signed the prescription for this visit yet.' : mine ? null : user.role === 'DOCTOR' ? `Only ${appointment.doctor.fullName} can write the prescription for this visit.` : 'Only a doctor can write a prescription.',
      })
    }
    if (path === '/prescriptions' && method === 'POST') {
      const appointment = appointments.find((candidate) => candidate.id === body.appointmentId) as FakeAppointment
      if (!(user.role === 'DOCTOR' && user.id === appointment.doctor.id)) return problem(403, 'Forbidden')
      const patient = patients.find((candidate) => candidate.id === appointment.patient.id) as Json
      const prescription = {
        id: nextId('rx'),
        status: 'DRAFT',
        appointmentId: appointment.id,
        visitDate: appointment.appointmentDate,
        patient: { id: patient.id, patientCode: patient.patientCode, fullName: patient.fullName, ageYears: patient.ageYears ?? null, gender: patient.gender },
        doctor: { id: user.id, fullName: user.fullName, qualification: credentials[user.id].qualification, registrationNo: credentials[user.id].registrationNo },
        vitals: { bloodPressure: null, pulse: null, temperature: null, weight: null },
        complaints: null,
        diagnosis: null,
        advice: null,
        followUpDate: null,
        followUpInstructions: null,
        followUpReminderDays: null,
        items: [],
        signedAt: null,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        version: 0,
      }
      prescriptions.push(prescription)
      // As on the server: starting to write starts the consultation.
      if (appointment.status === 'CHECKED_IN') appointment.status = 'IN_CONSULTATION'
      return json(201, prescriptionJson(prescription, user))
    }
    if (path === '/prescriptions' && method === 'GET') {
      return json(
        200,
        prescriptions
          .filter((p) => (p.patient as { id: string }).id === query.get('patientId') && (p.status === 'FINALIZED' || user.role === 'DOCTOR'))
          .map((p) => ({ id: p.id, status: p.status, appointmentId: p.appointmentId, visitDate: p.visitDate, doctorName: (p.doctor as { fullName: string }).fullName, diagnosis: p.diagnosis, medicineCount: (p.items as unknown[]).length, signedAt: p.signedAt })),
      )
    }
    match = /^\/prescriptions\/([^/]+)(\/sign|\/pdf)?$/.exec(path)
    if (match) {
      const prescription = prescriptions.find((candidate) => candidate.id === match![1])
      if (!prescription || (prescription.status === 'DRAFT' && user.role !== 'DOCTOR')) return problem(404, 'Prescription not found')
      if (match[2] === '/pdf') return new Response('%PDF-synthetic', { status: 200, headers: { 'Content-Type': 'application/pdf' } })
      if (method === 'PUT') {
        if (prescription.status !== 'DRAFT') return problem(409, 'A signed prescription cannot be changed.', { code: 'ALREADY_SIGNED' })
        Object.assign(prescription, body, { version: prescription.version + 1 })
      }
      if (match[2] === '/sign' && method === 'POST') {
        if (!prescription.diagnosis) {
          return json(400, { status: 400, detail: 'The prescription is not complete enough to sign', errors: [{ field: 'diagnosis', message: 'Enter the diagnosis before signing' }] })
        }
        Object.assign(prescription, { status: 'FINALIZED', signedAt: new Date().toISOString(), version: prescription.version + 1 })
        // As on the server: signing completes the visit.
        const visit = appointments.find((candidate) => candidate.id === prescription.appointmentId)
        if (visit && ['CHECKED_IN', 'IN_CONSULTATION'].includes(visit.status)) {
          visit.status = 'COMPLETED'
          visit.followUpDate = prescription.followUpDate ?? null
        }
      }
      return json(200, prescriptionJson(prescription, user))
    }

    if (path === '/online-booking/desk') return json(200, { bookings: [], requests: [] })

    // -- messages and reports
    if (path === '/notifications/provider') return json(200, { provider: options.demoMode ? 'MOCK' : 'DISABLED', enabled: Boolean(options.demoMode), simulated: Boolean(options.demoMode) })
    if (path === '/notifications' && method === 'GET') return json(200, { items: [], page: 0, size: 20, totalItems: 0, totalPages: 0 })
    if (path === '/reports/summary' && method === 'GET') {
      const from = query.get('from') ?? today
      const to = query.get('to') ?? from
      const inRange = appointments.filter((a) => a.appointmentDate >= from && a.appointmentDate <= to && (!query.get('doctorId') || a.doctor.id === query.get('doctorId')))
      const billable = inRange.filter((a) => a.billedAmount !== null && !['CANCELLED', 'NO_SHOW'].includes(a.status))
      const billed = billable.reduce((sum, a) => sum + (a.billedAmount as number), 0)
      const live = payments.filter((payment) => !payment.voided && inRange.some((a) => a.id === payment.appointmentId))
      const collected = live.reduce((sum, payment) => sum + payment.amount, 0)
      const pending = billable.reduce((sum, a) => sum + billingOf(a).pendingAmount, 0)
      const seesMoney = user.owner
      return json(200, {
        from,
        to,
        doctorId: query.get('doctorId'),
        appointments: {
          total: inRange.length,
          completed: inRange.filter((a) => a.status === 'COMPLETED').length,
          cancelled: inRange.filter((a) => a.status === 'CANCELLED').length,
          noShow: inRange.filter((a) => a.status === 'NO_SHOW').length,
        },
        newPatients: patients.length,
        recalls: { due: 0, reminded: 0, booked: 0, completed: 0, closedWithoutVisit: 0, conversionPercent: null },
        revenueVisible: seesMoney,
        revenue: seesMoney ? { billed, collected, pending, collectedByMode: { CASH: 0, UPI: collected, CARD: 0 } } : null,
        daily: [{ date: from, appointments: inRange.length, completed: 0, cancelled: 0, noShow: 0, billed: seesMoney ? billed : null, collected: seesMoney ? collected : null }],
        monthly: seesMoney ? Array.from({ length: 12 }, (_, index) => ({ month: `2027-${String(index + 1).padStart(2, '0')}`, billed: index === 11 ? billed : 0, collected: index === 11 ? collected : 0 })) : null,
      })
    }

    return problem(404, `The fake API has no handler for ${method} ${path}`)
  }

  /** Drop-in replacement for window.fetch. */
  async function fetchImpl(input: RequestInfo | URL, init: RequestInit = {}): Promise<Response> {
    const url = new URL(String(input), 'http://localhost')
    const method = (init.method ?? 'GET').toUpperCase()
    calls.push(`${method} ${url.pathname}`)
    const headers = new Headers(init.headers)
    const token = headers.get('Authorization')?.replace('Bearer token-', '')
    const user = users.find((candidate) => candidate.id === token) ?? null
    const body = typeof init.body === 'string' && init.body ? (JSON.parse(init.body) as Json) : {}
    return handle(method, url, body, user)
  }

  return {
    fetch: fetchImpl as typeof fetch,
    /** Every request made, as "METHOD /path", in order. */
    calls,
    state: { patients, appointments, payments, prescriptions, clinic: () => clinic },
  }
}
