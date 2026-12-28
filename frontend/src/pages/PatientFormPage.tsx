import { UserX } from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router'

import { PageHeader } from '@/components/PageHeader'
import { PatientForm } from '@/components/patients/PatientForm'
import { toFormValues } from '@/components/patients/patientFormSchema'
import { EmptyState, ErrorState } from '@/components/StateViews'
import { buttonVariants } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { useCreatePatient, usePatient, useUpdatePatient } from '@/hooks/usePatients'
import { ApiError, errorMessage } from '@/services/http'
import type { Patient } from '@/services/patients'

/** /patients/new */
export function PatientRegisterPage() {
  const navigate = useNavigate()
  const create = useCreatePatient()

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title="Register patient"
        description="Fields marked * are required."
        back={{ to: '/patients', label: 'Patients' }}
      />
      <PatientForm
        submitLabel="Register patient"
        cancelTo="/patients"
        isSubmitting={create.isPending}
        error={create.error}
        onSubmit={(input) =>
          create.mutate(input, {
            onSuccess: (patient) => navigate(`/patients/${patient.id}`, { replace: true }),
          })
        }
      />
    </div>
  )
}

/** /patients/:id/edit */
export function PatientEditPage() {
  const { id } = useParams()
  const patient = usePatient(id)
  const back = { to: id ? `/patients/${id}` : '/patients', label: 'Patient' }

  if (patient.isPending) {
    return (
      <div className="mx-auto max-w-3xl">
        <PageHeader title="Edit patient" back={back} />
        <div role="status" aria-label="Loading patient" className="space-y-5">
          <Skeleton className="h-64" />
          <Skeleton className="h-40" />
        </div>
      </div>
    )
  }

  if (patient.isError) {
    const notFound = patient.error instanceof ApiError && patient.error.status === 404
    return (
      <div className="mx-auto max-w-3xl">
        <PageHeader title="Edit patient" back={{ to: '/patients', label: 'Patients' }} />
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
      </div>
    )
  }

  // Keyed by version: after a conflict and reload, the form starts again from
  // the latest saved values.
  return <EditForm key={patient.data.version} patient={patient.data} />
}

function EditForm({ patient }: { patient: Patient }) {
  const navigate = useNavigate()
  const update = useUpdatePatient(patient.id)
  const detailsPath = `/patients/${patient.id}`

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title={`Edit ${patient.fullName}`}
        description={<span className="font-mono text-xs">{patient.patientCode}</span>}
        back={{ to: detailsPath, label: 'Patient' }}
      />
      <PatientForm
        initialValues={toFormValues(patient)}
        version={patient.version}
        submitLabel="Save changes"
        cancelTo={detailsPath}
        isSubmitting={update.isPending}
        error={update.error}
        onSubmit={(input) =>
          update.mutate(input, {
            onSuccess: () => navigate(detailsPath, { replace: true }),
          })
        }
      />
    </div>
  )
}
