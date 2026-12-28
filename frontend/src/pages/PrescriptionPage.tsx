import { FileText, Loader2, Plus, Trash2 } from 'lucide-react'
import { useMemo, useState, type ReactNode } from 'react'
import { Link, Navigate, useNavigate, useParams } from 'react-router'

import { FollowUpFields } from '@/components/appointments/FollowUpFields'
import { PageHeader } from '@/components/PageHeader'
import { MedicineNameInput } from '@/components/prescriptions/MedicineNameInput'
import { buildMedicineOptions } from '@/components/prescriptions/medicineSearch'
import { PdfPreviewDialog } from '@/components/prescriptions/PdfPreviewDialog'
import {
  draftProblem,
  emptyRow,
  isDirty,
  toContent,
  toDraftForm,
  type DraftForm,
  type MedicineRow,
} from '@/components/prescriptions/prescriptionDraft'
import { Alert, EmptyState, ErrorState } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { ConfirmDialog } from '@/components/ui/dialog'
import { Input, Textarea } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { Table, TableBody, TableCell, TableHead, TableHeaderCell, TableRow } from '@/components/ui/table'
import {
  useCreatePrescription,
  useDiscardPrescription,
  useMedicineNames,
  usePrescription,
  useSavePrescription,
  useSignPrescription,
  useVisitPrescription,
} from '@/hooks/usePrescriptions'
import { formatLongDate } from '@/lib/datetime'
import { formatDateTime, GENDER_LABELS } from '@/lib/format'
import { reminderLabel } from '@/services/followUps'
import { ApiError, errorMessage } from '@/services/http'
import type { Gender } from '@/services/patients'
import type { Prescription } from '@/services/prescriptions'

/** /appointments/:appointmentId/prescription: the prescription of a visit, or the way to start one. */
export function VisitPrescriptionPage() {
  const { appointmentId } = useParams()
  const navigate = useNavigate()
  const visit = useVisitPrescription(appointmentId)
  const create = useCreatePrescription()
  const back = { to: '/queue', label: 'Queue' }

  if (visit.isPending) return <Loading back={back} />
  if (visit.isError) {
    return (
      <Frame back={back}>
        <Card>
          {visit.error instanceof ApiError && visit.error.status === 404 ? (
            <EmptyState
              icon={FileText}
              title="Visit not found"
              description="This appointment does not exist in your clinic, or the link is wrong."
            />
          ) : (
            <ErrorState
              title="The prescription could not be loaded"
              message={errorMessage(visit.error)}
              onRetry={() => void visit.refetch()}
            />
          )}
        </Card>
      </Frame>
    )
  }

  if (visit.data.prescription) {
    return <Navigate to={`/prescriptions/${visit.data.prescription.id}`} replace />
  }

  return (
    <Frame back={back}>
      {create.isError && (
        <div className="mb-4">
          <Alert title="The prescription could not be started">{errorMessage(create.error)}</Alert>
        </div>
      )}
      <Card>
        <EmptyState
          icon={FileText}
          title="No prescription for this visit"
          description={
            visit.data.canCreate
              ? 'Start a prescription to record the diagnosis and the medicines you prescribe.'
              : (visit.data.cannotCreateReason ?? 'A prescription has not been written for this visit.')
          }
          action={
            visit.data.canCreate ? (
              <Button
                disabled={create.isPending}
                onClick={() =>
                  create.mutate(visit.data.appointmentId, {
                    onSuccess: (prescription) => navigate(`/prescriptions/${prescription.id}`, { replace: true }),
                  })
                }
              >
                {create.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
                Start prescription
              </Button>
            ) : undefined
          }
        />
      </Card>
    </Frame>
  )
}

/** /prescriptions/:id: the editor for its author while a draft; read-only for everyone else and once signed. */
export function PrescriptionPage() {
  const { id } = useParams()
  const prescription = usePrescription(id)
  const back = { to: '/queue', label: 'Queue' }

  if (prescription.isPending) return <Loading back={back} />
  if (prescription.isError) {
    const notFound = prescription.error instanceof ApiError && prescription.error.status === 404
    return (
      <Frame back={back}>
        <Card>
          {notFound ? (
            <EmptyState
              icon={FileText}
              title="Prescription not found"
              description="It does not exist in your clinic, has been discarded, or has not been signed yet."
              action={
                <Link to="/queue" className={buttonVariants({ variant: 'outline' })}>
                  Back to the queue
                </Link>
              }
            />
          ) : (
            <ErrorState
              title="The prescription could not be loaded"
              message={errorMessage(prescription.error)}
              onRetry={() => void prescription.refetch()}
            />
          )}
        </Card>
      </Frame>
    )
  }

  const data = prescription.data
  return data.canEdit ? <Editor key={data.id} prescription={data} /> : <ReadOnly prescription={data} />
}

function Frame({ back, children }: { back: { to: string; label: string }; children: ReactNode }) {
  return (
    <div className="mx-auto max-w-4xl">
      <PageHeader title="Prescription" back={back} />
      {children}
    </div>
  )
}

function Loading({ back }: { back: { to: string; label: string } }) {
  return (
    <Frame back={back}>
      <div role="status" aria-label="Loading prescription" className="space-y-4">
        <Skeleton className="h-20" />
        <Skeleton className="h-64" />
      </div>
    </Frame>
  )
}

/** Who the prescription is for and who wrote it; shown on both the editor and the read-only view. */
function Summary({ prescription }: { prescription: Prescription }) {
  const patient = prescription.patient
  const details = [
    patient.patientCode,
    patient.ageYears === null ? null : `${patient.ageYears} yrs`,
    patient.gender ? GENDER_LABELS[patient.gender as Gender] : null,
  ].filter(Boolean)
  return (
    <Card className="mb-4">
      <CardContent className="grid gap-3 sm:grid-cols-3">
        <div>
          <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">Patient</p>
          <Link to={`/patients/${patient.id}`} className="font-medium hover:text-primary hover:underline">
            {patient.fullName}
          </Link>
          <p className="text-sm text-muted-foreground">{details.join(' · ')}</p>
        </div>
        <div>
          <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">Doctor</p>
          <p className="font-medium">{prescription.doctor.fullName}</p>
          <p className="text-sm text-muted-foreground">
            {prescription.doctor.registrationNo ? `Reg. No. ${prescription.doctor.registrationNo}` : 'No registration number on file'}
          </p>
        </div>
        <div>
          <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">Visit</p>
          <p className="font-medium">{prescription.visitDate ? formatLongDate(prescription.visitDate) : '—'}</p>
          <p className="mt-0.5">
            {prescription.status === 'FINALIZED' ? (
              <Badge variant="success">Signed</Badge>
            ) : (
              <Badge variant="warning">Draft, not signed</Badge>
            )}
          </p>
        </div>
      </CardContent>
    </Card>
  )
}

// -- editor ------------------------------------------------------------------

const MEDICINE_FIELDS: { field: keyof Omit<MedicineRow, 'key'>; label: string; className: string }[] = [
  { field: 'medicineName', label: 'Medicine', className: 'sm:col-span-2' },
  { field: 'dosage', label: 'Dosage', className: '' },
  { field: 'frequency', label: 'Frequency', className: '' },
  { field: 'duration', label: 'Duration', className: '' },
  { field: 'instructions', label: 'Instructions', className: 'sm:col-span-3' },
]

function Editor({ prescription }: { prescription: Prescription }) {
  const navigate = useNavigate()
  const save = useSavePrescription(prescription.id)
  const sign = useSignPrescription(prescription.id)
  const discard = useDiscardPrescription(prescription.id)
  // Loaded with the page. Until it arrives, or if it fails, the common names are suggested.
  const clinicMedicines = useMedicineNames().data
  const medicineOptions = useMemo(() => buildMedicineOptions(clinicMedicines ?? []), [clinicMedicines])

  const [form, setForm] = useState<DraftForm>(() => {
    const initial = toDraftForm(prescription)
    return initial.rows.length > 0 ? initial : { ...initial, rows: [emptyRow()] }
  })
  const [problem, setProblem] = useState<string | null>(null)
  const [failure, setFailure] = useState<unknown>(null)
  const [savedNote, setSavedNote] = useState(false)
  const [confirming, setConfirming] = useState<'sign' | 'discard' | null>(null)
  const [previewing, setPreviewing] = useState(false)

  const busy = save.isPending || sign.isPending || discard.isPending
  const dirty = isDirty(form, prescription)
  function change(patch: Partial<DraftForm>) {
    setSavedNote(false)
    setForm((current) => ({ ...current, ...patch }))
  }

  function changeRow(key: number, patch: Partial<MedicineRow>) {
    change({ rows: form.rows.map((row) => (row.key === key ? { ...row, ...patch } : row)) })
  }

  /** Saves if there is anything to save. Resolves with the latest saved copy, or null if it failed. */
  async function saveIfNeeded(): Promise<Prescription | null> {
    const invalid = draftProblem(form)
    setProblem(invalid)
    setFailure(null)
    if (invalid) return null
    if (!dirty) return prescription
    try {
      return await save.mutateAsync(toContent(form, prescription.version))
    } catch (error) {
      setFailure(error)
      return null
    }
  }

  async function handleSave() {
    const saved = await saveIfNeeded()
    if (saved) setSavedNote(true)
  }

  async function handlePreview() {
    // The preview shows what is saved, so save first.
    if (await saveIfNeeded()) setPreviewing(true)
  }

  async function handleSign() {
    setConfirming(null)
    const saved = await saveIfNeeded()
    if (!saved) return
    try {
      await sign.mutateAsync(saved.version)
    } catch (error) {
      setFailure(error)
    }
  }

  function handleDiscard() {
    setConfirming(null)
    discard.mutate(undefined, {
      onSuccess: () => navigate(`/appointments/${prescription.appointmentId}/prescription`, { replace: true }),
      onError: (error) => setFailure(error),
    })
  }

  return (
    <div className="mx-auto max-w-4xl">
      <PageHeader title="Prescription" back={{ to: '/queue', label: 'Queue' }} />
      <Summary prescription={prescription} />

      <div className="space-y-4">
        {problem && <Alert title={problem} />}
        <Failure error={failure} />

        <Card>
          <CardHeader>
            <CardTitle>Vitals</CardTitle>
          </CardHeader>
          <CardContent className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <TextField label="Blood pressure" value={form.bloodPressure} onChange={(v) => change({ bloodPressure: v })} maxLength={30} />
            <TextField label="Pulse" value={form.pulse} onChange={(v) => change({ pulse: v })} maxLength={30} />
            <TextField label="Temperature" value={form.temperature} onChange={(v) => change({ temperature: v })} maxLength={30} />
            <TextField label="Weight" value={form.weight} onChange={(v) => change({ weight: v })} maxLength={30} />
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>Clinical notes</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <AreaField
              label="Complaints and clinical notes"
              value={form.complaints}
              onChange={(v) => change({ complaints: v })}
              maxLength={2000}
            />
            <AreaField
              label="Diagnosis"
              required
              value={form.diagnosis}
              onChange={(v) => change({ diagnosis: v })}
              maxLength={1000}
              rows={2}
            />
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>Medicines</CardTitle>
          </CardHeader>
          <CardContent className="space-y-3">
            {form.rows.length === 0 && (
              <p className="text-sm text-muted-foreground">No medicines. A prescription can be advice only.</p>
            )}
            {form.rows.map((row, index) => (
              <fieldset key={row.key} className="rounded-lg border border-border p-3">
                <legend className="px-1 text-sm font-medium">Medicine {index + 1}</legend>
                <div className="grid gap-3 sm:grid-cols-5">
                  {MEDICINE_FIELDS.map(({ field, label, className }) => (
                    <div key={field} className={className}>
                      <label htmlFor={`rx-${row.key}-${field}`} className="mb-1 block text-xs font-medium text-muted-foreground">
                        {label}
                      </label>
                      {field === 'medicineName' ? (
                        <MedicineNameInput
                          id={`rx-${row.key}-${field}`}
                          value={row.medicineName}
                          options={medicineOptions}
                          onChange={(medicineName) => changeRow(row.key, { medicineName })}
                          onPicked={() => document.getElementById(`rx-${row.key}-dosage`)?.focus()}
                        />
                      ) : (
                        <Input
                          id={`rx-${row.key}-${field}`}
                          autoComplete="off"
                          maxLength={field === 'instructions' ? 300 : 100}
                          value={row[field]}
                          onChange={(event) => changeRow(row.key, { [field]: event.target.value })}
                        />
                      )}
                    </div>
                  ))}
                  <div className="flex items-end sm:col-span-2 sm:justify-end">
                    <Button
                      variant="ghost"
                      size="sm"
                      aria-label={`Remove medicine ${index + 1}`}
                      onClick={() => change({ rows: form.rows.filter((other) => other.key !== row.key) })}
                    >
                      <Trash2 aria-hidden="true" />
                      Remove
                    </Button>
                  </div>
                </div>
              </fieldset>
            ))}
            <Button
              variant="outline"
              size="sm"
              disabled={form.rows.length >= 30}
              onClick={() => change({ rows: [...form.rows, emptyRow()] })}
            >
              <Plus aria-hidden="true" />
              Add medicine
            </Button>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>Advice and follow-up</CardTitle>
          </CardHeader>
          <CardContent className="grid gap-4 sm:grid-cols-3">
            <div className="sm:col-span-2">
              <AreaField label="Advice" value={form.advice} onChange={(v) => change({ advice: v })} maxLength={2000} />
            </div>
            <FollowUpFields
              value={{
                required: form.followUpRequired,
                date: form.followUpDate,
                instructions: form.followUpInstructions,
                reminderDays: form.followUpReminderDays,
              }}
              onChange={(value) =>
                change({
                  followUpRequired: value.required,
                  followUpDate: value.date,
                  followUpInstructions: value.instructions,
                  followUpReminderDays: value.reminderDays,
                })
              }
            />
          </CardContent>
        </Card>

        <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <Button variant="ghost" disabled={busy} onClick={() => setConfirming('discard')}>
            Discard draft
          </Button>
          <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
            {savedNote && !dirty && (
              <p role="status" className="text-sm text-success">
                Draft saved
              </p>
            )}
            <Button variant="outline" disabled={busy} onClick={() => void handlePreview()}>
              Preview PDF
            </Button>
            <Button variant="outline" disabled={busy || !dirty} onClick={() => void handleSave()}>
              {save.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
              Save draft
            </Button>
            <Button disabled={busy} onClick={() => setConfirming('sign')}>
              {sign.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
              Sign prescription
            </Button>
          </div>
        </div>
      </div>

      {confirming === 'sign' && (
        <ConfirmDialog
          title="Sign this prescription?"
          body={`You are signing as ${prescription.doctor.fullName}. Once signed it cannot be edited or discarded. Signing also completes the visit.`}
          confirmLabel="Sign prescription"
          cancelLabel="Keep editing"
          onConfirm={() => void handleSign()}
          onCancel={() => setConfirming(null)}
        />
      )}
      {confirming === 'discard' && (
        <ConfirmDialog
          title="Discard this draft?"
          body="Everything entered in this draft will be deleted. This cannot be undone."
          confirmLabel="Discard draft"
          cancelLabel="Keep draft"
          destructive
          onConfirm={handleDiscard}
          onCancel={() => setConfirming(null)}
        />
      )}
      {previewing && (
        <PdfPreviewDialog
          prescriptionId={prescription.id}
          fileName={pdfName(prescription)}
          draft
          onClose={() => setPreviewing(false)}
        />
      )}
    </div>
  )
}

function pdfName(prescription: Prescription): string {
  const suffix = prescription.status === 'DRAFT' ? '-draft' : ''
  return `prescription-${prescription.patient.patientCode}-${prescription.visitDate ?? 'undated'}${suffix}.pdf`
}

/** A failed save or signature. Missing fields are listed one per line. */
function Failure({ error }: { error: unknown }) {
  if (!error) return null
  if (error instanceof ApiError && error.fieldErrors.length > 0) {
    return (
      <Alert title={error.status === 400 ? 'Complete these before signing or saving' : 'The prescription was not saved'}>
        <ul className="list-disc pl-5">
          {error.fieldErrors.map((fieldError) => (
            <li key={fieldError.field}>{fieldError.message}</li>
          ))}
        </ul>
      </Alert>
    )
  }
  return <Alert title="The prescription was not saved">{errorMessage(error)}</Alert>
}

function TextField({
  label,
  value,
  onChange,
  maxLength,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  maxLength: number
}) {
  const id = `rx-${label.toLowerCase().replace(/\s+/g, '-')}`
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium">
        {label}
      </label>
      <Input id={id} autoComplete="off" maxLength={maxLength} value={value} onChange={(event) => onChange(event.target.value)} />
    </div>
  )
}

function AreaField({
  label,
  value,
  onChange,
  maxLength,
  rows = 3,
  required,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  maxLength: number
  rows?: number
  required?: boolean
}) {
  const id = `rx-${label.toLowerCase().replace(/\s+/g, '-')}`
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium">
        {label}
        {required && <span className="font-normal text-muted-foreground"> (needed to sign)</span>}
      </label>
      <Textarea id={id} rows={rows} maxLength={maxLength} value={value} onChange={(event) => onChange(event.target.value)} />
    </div>
  )
}

// -- read-only ---------------------------------------------------------------

function ReadOnly({ prescription }: { prescription: Prescription }) {
  const [previewing, setPreviewing] = useState(false)
  const signed = prescription.status === 'FINALIZED'
  const vitals = [
    ['BP', prescription.vitals.bloodPressure],
    ['Pulse', prescription.vitals.pulse],
    ['Temperature', prescription.vitals.temperature],
    ['Weight', prescription.vitals.weight],
  ].filter(([, value]) => value)

  return (
    <div className="mx-auto max-w-4xl">
      <PageHeader
        title="Prescription"
        back={{ to: `/patients/${prescription.patient.id}`, label: prescription.patient.fullName }}
        actions={
          <Button onClick={() => setPreviewing(true)}>
            <FileText aria-hidden="true" />
            {signed ? 'View and print PDF' : 'Preview PDF'}
          </Button>
        }
      />
      <Summary prescription={prescription} />

      {!signed && (
        <div className="mb-4">
          <Alert tone="warning" title="This is a draft">
            Only {prescription.doctor.fullName} can edit or sign it. It is not valid until signed.
          </Alert>
        </div>
      )}

      <Card>
        <CardContent className="space-y-5">
          {vitals.length > 0 && (
            <Section title="Vitals">{vitals.map(([label, value]) => `${label}: ${value}`).join('   ·   ')}</Section>
          )}
          {prescription.complaints && (
            <Section title="Complaints and clinical notes">
              <span className="whitespace-pre-wrap">{prescription.complaints}</span>
            </Section>
          )}
          <Section title="Diagnosis">
            {prescription.diagnosis ? (
              <span className="whitespace-pre-wrap">{prescription.diagnosis}</span>
            ) : (
              <span className="text-muted-foreground">Not recorded</span>
            )}
          </Section>

          <Section title="Medicines">
            {prescription.items.length === 0 ? (
              <span className="text-muted-foreground">None prescribed</span>
            ) : (
              <Table className="min-w-[36rem]">
                <TableHead>
                  <TableRow>
                    <TableHeaderCell>#</TableHeaderCell>
                    <TableHeaderCell>Medicine</TableHeaderCell>
                    <TableHeaderCell>Dosage</TableHeaderCell>
                    <TableHeaderCell>Frequency</TableHeaderCell>
                    <TableHeaderCell>Duration</TableHeaderCell>
                    <TableHeaderCell>Instructions</TableHeaderCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {prescription.items.map((item, index) => (
                    <TableRow key={index}>
                      <TableCell className="text-muted-foreground">{index + 1}</TableCell>
                      <TableHeaderCell scope="row">{item.medicineName}</TableHeaderCell>
                      <TableCell>{item.dosage ?? '—'}</TableCell>
                      <TableCell>{item.frequency ?? '—'}</TableCell>
                      <TableCell>{item.duration ?? '—'}</TableCell>
                      <TableCell>{item.instructions ?? '—'}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            )}
          </Section>

          {prescription.advice && (
            <Section title="Advice">
              <span className="whitespace-pre-wrap">{prescription.advice}</span>
            </Section>
          )}
          {prescription.followUpDate && (
            <Section title="Follow-up">
              {formatLongDate(prescription.followUpDate)}
              {prescription.followUpInstructions && (
                <span className="mt-1 block whitespace-pre-wrap">{prescription.followUpInstructions}</span>
              )}
              {prescription.followUpReminderDays !== null && (
                <span className="mt-1 block text-muted-foreground">
                  Reminder: {reminderLabel(prescription.followUpReminderDays).toLowerCase()}
                </span>
              )}
            </Section>
          )}
        </CardContent>
      </Card>

      {signed && prescription.signedAt && (
        <p className="mt-4 text-sm text-muted-foreground">
          Signed electronically by {prescription.doctor.fullName} on {formatDateTime(prescription.signedAt)}. A signed
          prescription cannot be changed.
        </p>
      )}

      {previewing && (
        <PdfPreviewDialog
          prescriptionId={prescription.id}
          fileName={pdfName(prescription)}
          draft={!signed}
          onClose={() => setPreviewing(false)}
        />
      )}
    </div>
  )
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h2 className="text-xs font-semibold uppercase tracking-wide text-primary">{title}</h2>
      <div className="mt-1 text-sm">{children}</div>
    </section>
  )
}
