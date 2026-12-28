import { QrCode } from 'lucide-react'
import { useId, useState } from 'react'
import { Link } from 'react-router'

import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Select } from '@/components/ui/input'
import { useBookAppointment, useDoctors } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import {
  useConfirmRegistrationRequest,
  useRegistrationRequests,
  useRejectRegistrationRequest,
} from '@/hooks/useSelfRegistration'
import { GENDER_LABELS } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { ApiError, errorMessage, type ExistingPatientRef } from '@/services/http'
import type { Patient } from '@/services/patients'
import type { RegistrationRequest } from '@/services/selfRegistration'

interface Problem {
  message: string
  existing: ExistingPatientRef | null
}

/**
 * People who filled in the QR form and are waiting for the front desk.
 * Confirming registers them as a patient; nothing is a patient record until
 * then. "Confirm and add to queue" also adds them to the chosen doctor's
 * queue as a walk-in, so the desk does not have to look them up again.
 * Shows nothing at all when nobody is waiting.
 */
export function PendingRegistrations() {
  const { user } = useAuth()
  const requests = useRegistrationRequests()
  const doctors = useDoctors()
  const confirm = useConfirmRegistrationRequest()
  const reject = useRejectRegistrationRequest()
  const book = useBookAppointment()
  const doctorSelectId = useId()

  const [chosenDoctorId, setChosenDoctorId] = useState('')
  const [busyId, setBusyId] = useState<string | null>(null)
  const [problems, setProblems] = useState<Record<string, Problem | undefined>>({})
  const [notice, setNotice] = useState<{ tone: 'ok' | 'warning'; text: string; patient?: Patient } | null>(null)

  const doctorList = doctors.data ?? []
  // The signed-in doctor's own queue by default; otherwise the first doctor.
  const doctorId =
    chosenDoctorId ||
    (doctorList.find((doctor) => doctor.id === user?.id) ?? doctorList[0])?.id ||
    ''
  const doctor = doctorList.find((candidate) => candidate.id === doctorId)

  function fail(id: string, error: unknown) {
    setProblems((current) => ({
      ...current,
      [id]: {
        message: errorMessage(error),
        existing: error instanceof ApiError && error.existingPatient ? error.existingPatient : null,
      },
    }))
  }

  async function handleConfirm(request: RegistrationRequest, addToQueue: boolean) {
    setBusyId(request.id)
    setNotice(null)
    setProblems((current) => ({ ...current, [request.id]: undefined }))
    let patient: Patient
    try {
      patient = await confirm.mutateAsync(request.id)
    } catch (error) {
      fail(request.id, error)
      setBusyId(null)
      return
    }
    if (!addToQueue || !doctor) {
      setNotice({ tone: 'ok', text: `${patient.fullName} is registered as ${patient.patientCode}.`, patient })
      setBusyId(null)
      return
    }
    try {
      const visit = await book.mutateAsync({ type: 'WALK_IN', patientId: patient.id, doctorId: doctor.id, reason: null })
      setNotice({
        tone: 'ok',
        text: `${patient.fullName} is registered as ${patient.patientCode} and is in ${doctor.fullName}'s queue with token ${visit.tokenNumber}.`,
        patient,
      })
    } catch (error) {
      // The patient exists now; only the queue step failed.
      setNotice({
        tone: 'warning',
        text: `${patient.fullName} is registered as ${patient.patientCode}, but was not added to the queue: ${errorMessage(error)} Add them from the Queue page.`,
        patient,
      })
    } finally {
      setBusyId(null)
    }
  }

  async function handleDismiss(request: RegistrationRequest) {
    setBusyId(request.id)
    try {
      await reject.mutateAsync(request.id)
    } catch (error) {
      fail(request.id, error)
    } finally {
      setBusyId(null)
    }
  }

  const waiting = requests.data ?? []
  if (waiting.length === 0 && !notice) return null

  const noticeLine = notice && (
    <p
      role="status"
      className={
        notice.tone === 'ok'
          ? 'rounded-md border border-success/30 bg-success-soft px-4 py-3 text-sm text-success'
          : 'rounded-md border border-warning/30 bg-warning-soft px-4 py-3 text-sm text-warning'
      }
    >
      {notice.text}{' '}
      {notice.patient && (
        <Link to={`/patients/${notice.patient.id}`} className="font-medium underline">
          Open patient
        </Link>
      )}
    </p>
  )

  if (waiting.length === 0) return <div className="mb-4">{noticeLine}</div>

  return (
    <Card className="mb-4 border-primary/40">
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <QrCode className="size-5 text-primary" aria-hidden="true" />
          Waiting to be confirmed ({waiting.length})
        </CardTitle>
      </CardHeader>
      <CardContent>
        {noticeLine && <div className="mb-3">{noticeLine}</div>}
        <p className="mb-3 text-sm text-muted-foreground">
          These people registered from the QR code. Check the details with the person at the desk, then confirm.
        </p>
        {doctorList.length > 1 && (
          <div className="mb-3 flex flex-col gap-1.5 sm:flex-row sm:items-center sm:gap-3">
            <label htmlFor={doctorSelectId} className="text-sm font-medium">
              Add to the queue of
            </label>
            <Select
              id={doctorSelectId}
              className="sm:w-64"
              value={doctorId}
              onChange={(event) => setChosenDoctorId(event.target.value)}
            >
              {doctorList.map((candidate) => (
                <option key={candidate.id} value={candidate.id}>
                  {candidate.fullName}
                </option>
              ))}
            </Select>
          </div>
        )}
        <ul aria-label="Registrations waiting to be confirmed" className="divide-y divide-border">
          {waiting.map((request) => (
            <PendingRow
              key={request.id}
              request={request}
              problem={problems[request.id]}
              busy={busyId !== null}
              working={busyId === request.id}
              queueDoctorName={doctor?.fullName}
              onConfirm={(addToQueue) => void handleConfirm(request, addToQueue)}
              onDismiss={() => void handleDismiss(request)}
            />
          ))}
        </ul>
      </CardContent>
    </Card>
  )
}

function describe(request: RegistrationRequest): string {
  const parts = [formatPhone(request.phone), GENDER_LABELS[request.gender]]
  if (request.dateOfBirth) parts.push(`born ${request.dateOfBirth}`)
  else if (request.ageYears !== null) parts.push(`${request.ageYears} years`)
  if (request.city) parts.push(request.city)
  return parts.join(' · ')
}

interface PendingRowProps {
  request: RegistrationRequest
  problem: Problem | undefined
  /** Something is being saved; hold every button. */
  busy: boolean
  /** It is this row that is being saved. */
  working: boolean
  /** Undefined when the clinic has no doctor to queue for. */
  queueDoctorName: string | undefined
  onConfirm: (addToQueue: boolean) => void
  onDismiss: () => void
}

function PendingRow({ request, problem, busy, working, queueDoctorName, onConfirm, onDismiss }: PendingRowProps) {
  return (
    <li className="flex flex-col gap-2 py-3 lg:flex-row lg:items-center lg:justify-between">
      <div className="min-w-0">
        <p className="font-medium">{request.fullName}</p>
        <p className="text-sm text-muted-foreground">{describe(request)}</p>
        {request.allergies && <p className="text-sm text-muted-foreground">Allergies: {request.allergies}</p>}
        {problem && (
          <p role="alert" className="mt-1 text-sm text-destructive">
            {problem.message}{' '}
            {problem.existing && (
              <Link to={`/patients/${problem.existing.id}`} className="font-medium underline">
                Open {problem.existing.patientCode}
              </Link>
            )}
          </p>
        )}
      </div>
      <div className="flex shrink-0 flex-wrap gap-2">
        <Button variant="outline" size="sm" disabled={busy} aria-label={`Dismiss ${request.fullName}`} onClick={onDismiss}>
          Dismiss
        </Button>
        <Button
          variant={queueDoctorName ? 'outline' : 'default'}
          size="sm"
          disabled={busy}
          aria-label={`Confirm ${request.fullName}`}
          onClick={() => onConfirm(false)}
        >
          {working && !queueDoctorName ? 'Confirming…' : 'Confirm'}
        </Button>
        {queueDoctorName && (
          <Button
            size="sm"
            disabled={busy}
            aria-label={`Confirm ${request.fullName} and add to the queue of ${queueDoctorName}`}
            onClick={() => onConfirm(true)}
          >
            {working ? 'Working…' : 'Confirm and add to queue'}
          </Button>
        )}
      </div>
    </li>
  )
}
