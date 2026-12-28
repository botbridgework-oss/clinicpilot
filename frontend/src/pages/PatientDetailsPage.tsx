import { CalendarPlus, MessageCircle, Pencil, UserX } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link, useParams } from 'react-router'

import { PageHeader } from '@/components/PageHeader'
import { EmptyState, ErrorState } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { buttonVariants } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { usePatient } from '@/hooks/usePatients'
import { usePrescriptionHistory } from '@/hooks/usePrescriptions'
import { formatAge, formatDate, formatDateTime, GENDER_LABELS } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { ApiError, errorMessage } from '@/services/http'
import type { Patient } from '@/services/patients'

const BACK = { to: '/patients', label: 'Patients' }

export function PatientDetailsPage() {
  const { id } = useParams()
  const patient = usePatient(id)

  if (patient.isPending) {
    return (
      <>
        <PageHeader title={<Skeleton className="h-8 w-56" />} back={BACK} />
        <div role="status" aria-label="Loading patient" className="grid gap-5 lg:grid-cols-2">
          <Skeleton className="h-56" />
          <Skeleton className="h-56" />
        </div>
      </>
    )
  }

  if (patient.isError) {
    const notFound = patient.error instanceof ApiError && patient.error.status === 404
    return (
      <>
        <PageHeader title="Patient" back={BACK} />
        <Card>
          {notFound ? (
            <EmptyState
              icon={UserX}
              title="Patient not found"
              description="This patient does not exist in your clinic, or the link is wrong."
              action={
                <Link to="/patients" className={buttonVariants({ variant: 'outline' })}>
                  Back to patients
                </Link>
              }
            />
          ) : (
            <ErrorState
              title="The patient could not be loaded"
              message={errorMessage(patient.error)}
              onRetry={() => void patient.refetch()}
            />
          )}
        </Card>
      </>
    )
  }

  return <PatientDetails patient={patient.data} />
}

function PatientDetails({ patient }: { patient: Patient }) {
  const address = [patient.address, patient.city, patient.pincode].filter(Boolean).join(', ')

  return (
    <>
      <PageHeader
        title={patient.fullName}
        back={BACK}
        description={
          <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span className="font-mono text-xs">{patient.patientCode}</span>
            <span>
              {formatAge(patient)} · {GENDER_LABELS[patient.gender]}
            </span>
            {patient.whatsappOptIn ? (
              <Badge variant="success">
                <MessageCircle className="size-3" aria-hidden="true" />
                WhatsApp reminders on
              </Badge>
            ) : (
              <Badge>WhatsApp reminders off</Badge>
            )}
          </span>
        }
        actions={
          <>
            <Link to={`/patients/${patient.id}/edit`} className={buttonVariants({ variant: 'outline' })}>
              <Pencil aria-hidden="true" />
              Edit
            </Link>
            <Link to={`/appointments/new?patientId=${patient.id}`} className={buttonVariants()}>
              <CalendarPlus aria-hidden="true" />
              Book appointment
            </Link>
          </>
        }
      />

      <div className="grid gap-5 lg:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle>Contact and identity</CardTitle>
          </CardHeader>
          <CardContent>
            <dl className="grid gap-4 sm:grid-cols-2">
              <Detail label="Mobile number">
                <a href={`tel:${patient.phone}`} className="tabular-nums text-primary hover:underline">
                  {formatPhone(patient.phone)}
                </a>
              </Detail>
              <Detail label="Gender">{GENDER_LABELS[patient.gender]}</Detail>
              <Detail label="Date of birth">
                {patient.dateOfBirth === null
                  ? null
                  : patient.dobEstimated
                    ? `Not recorded (about ${patient.ageYears} years old)`
                    : formatDate(patient.dateOfBirth)}
              </Detail>
              <Detail label="Age">{patient.ageYears === null ? null : formatAge(patient)}</Detail>
              <Detail label="Address" className="sm:col-span-2">
                {address || null}
              </Detail>
            </dl>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>Medical</CardTitle>
          </CardHeader>
          <CardContent>
            <dl className="grid gap-4 sm:grid-cols-2">
              <Detail label="Blood group">{patient.bloodGroup}</Detail>
              <Detail label="Allergies">
                {patient.allergies && <Badge variant="warning">{patient.allergies}</Badge>}
              </Detail>
              <Detail label="Medical notes" className="sm:col-span-2">
                {patient.medicalNotes && <span className="whitespace-pre-wrap">{patient.medicalNotes}</span>}
              </Detail>
            </dl>
          </CardContent>
        </Card>
      </div>

      <PrescriptionHistory patientId={patient.id} />

      <p className="mt-5 text-xs text-muted-foreground">
        Registered {formatDateTime(patient.createdAt)} · Last updated {formatDateTime(patient.updatedAt)}
      </p>
    </>
  )
}

/** The patient's prescriptions, newest first. Drafts appear for doctors only. */
function PrescriptionHistory({ patientId }: { patientId: string }) {
  const history = usePrescriptionHistory(patientId)
  return (
    <Card className="mt-5">
      <CardHeader>
        <CardTitle>Prescriptions</CardTitle>
      </CardHeader>
      {history.isPending ? (
        <CardContent>
          <div role="status" aria-label="Loading prescriptions" className="space-y-2">
            <Skeleton className="h-4 w-2/5" />
            <Skeleton className="h-4 w-3/5" />
          </div>
        </CardContent>
      ) : history.isError ? (
        <CardContent>
          <p role="alert" className="text-sm text-destructive">
            {errorMessage(history.error)}{' '}
            <button type="button" className="font-medium underline" onClick={() => void history.refetch()}>
              Try again
            </button>
          </p>
        </CardContent>
      ) : history.data.length === 0 ? (
        <CardContent>
          <p className="text-sm text-muted-foreground">No prescriptions yet.</p>
        </CardContent>
      ) : (
        <ul className="divide-y divide-border">
          {history.data.map((item) => (
            <li key={item.id}>
              <Link to={`/prescriptions/${item.id}`} className="flex items-center justify-between gap-3 px-4 py-3 hover:bg-muted/50 sm:px-6">
                <span className="min-w-0">
                  <span className="block truncate font-medium">{item.diagnosis ?? 'No diagnosis recorded'}</span>
                  <span className="block text-sm text-muted-foreground">
                    {item.visitDate ? formatDate(item.visitDate) : 'Undated'} · {item.doctorName} ·{' '}
                    {item.medicineCount} {item.medicineCount === 1 ? 'medicine' : 'medicines'}
                  </span>
                </span>
                {item.status === 'FINALIZED' ? <Badge variant="success">Signed</Badge> : <Badge variant="warning">Draft</Badge>}
              </Link>
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}

function Detail({ label, className, children }: { label: string; className?: string; children: ReactNode }) {
  return (
    <div className={className}>
      <dt className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{label}</dt>
      <dd className="mt-1 text-sm">{children || <span className="text-muted-foreground">Not recorded</span>}</dd>
    </div>
  )
}
