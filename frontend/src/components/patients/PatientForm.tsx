import { zodResolver } from '@hookform/resolvers/zod'
import { Loader2 } from 'lucide-react'
import { useEffect, useMemo } from 'react'
import { useForm } from 'react-hook-form'
import { Link } from 'react-router'

import {
  buildPatientFormSchema,
  EMPTY_PATIENT_FORM,
  toPatientInput,
  type PatientFormValues,
} from '@/components/patients/patientFormSchema'
import { Alert } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input, Select, Textarea } from '@/components/ui/input'
import { useClinic } from '@/hooks/useClinic'
import { GENDER_LABELS, todayIsoDate } from '@/lib/format'
import { ApiError, errorMessage } from '@/services/http'
import { BLOOD_GROUPS, GENDERS, type PatientInput } from '@/services/patients'

interface PatientFormProps {
  initialValues?: PatientFormValues
  /** Sent back on update so a stale edit is rejected. Omit when creating. */
  version?: number
  submitLabel: string
  cancelTo: string
  isSubmitting: boolean
  /** The error from the last failed save, if any. */
  error: unknown
  onSubmit: (input: PatientInput) => void
}

const FORM_FIELDS = new Set<string>(Object.keys(EMPTY_PATIENT_FORM))

export function PatientForm({
  initialValues = EMPTY_PATIENT_FORM,
  version,
  submitLabel,
  cancelTo,
  isSubmitting,
  error,
  onSubmit,
}: PatientFormProps) {
  // Demo systems use phone numbers no real handset has; production never accepts them.
  const demoMode = useClinic().data?.demoMode ?? false
  const schema = useMemo(() => buildPatientFormSchema(demoMode), [demoMode])
  const {
    register,
    handleSubmit,
    setError,
    watch,
    formState: { errors },
  } = useForm<PatientFormValues>({
    resolver: zodResolver(schema),
    defaultValues: initialValues,
  })

  // Show the server's field-level errors next to the fields they belong to.
  useEffect(() => {
    if (!(error instanceof ApiError)) return
    let focused = false
    for (const fieldError of error.fieldErrors) {
      if (FORM_FIELDS.has(fieldError.field)) {
        setError(
          fieldError.field as keyof PatientFormValues,
          { type: 'server', message: fieldError.message },
          { shouldFocus: !focused },
        )
        focused = true
      }
    }
  }, [error, setError])

  const hasDateOfBirth = watch('dateOfBirth') !== ''

  return (
    <form
      noValidate
      onSubmit={handleSubmit((values) => onSubmit(toPatientInput(values, version)))}
      className="space-y-5"
    >
      <SaveError error={error} />

      <Card>
        <CardHeader>
          <CardTitle>Basic details</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4 sm:grid-cols-2">
          <Field label="Full name" required error={errors.fullName?.message} className="sm:col-span-2">
            {(props) => <Input autoComplete="off" {...props} {...register('fullName')} />}
          </Field>

          <Field
            label="Mobile number"
            required
            hint="10-digit Indian mobile number"
            error={errors.phone?.message}
          >
            {(props) => (
              <div className="flex">
                <span className="inline-flex h-10 items-center rounded-l-md border border-r-0 border-input bg-muted px-3 text-sm text-muted-foreground">
                  +91
                </span>
                <Input
                  type="tel"
                  inputMode="numeric"
                  autoComplete="off"
                  className="rounded-l-none"
                  {...props}
                  {...register('phone')}
                />
              </div>
            )}
          </Field>

          <Field label="Gender" required error={errors.gender?.message}>
            {(props) => (
              <Select {...props} {...register('gender')}>
                <option value="">Select gender</option>
                {GENDERS.map((gender) => (
                  <option key={gender} value={gender}>
                    {GENDER_LABELS[gender]}
                  </option>
                ))}
              </Select>
            )}
          </Field>

          <Field label="Date of birth" error={errors.dateOfBirth?.message}>
            {(props) => <Input type="date" max={todayIsoDate()} {...props} {...register('dateOfBirth')} />}
          </Field>

          <Field
            label="Age in years"
            hint={hasDateOfBirth ? 'Not needed: date of birth is filled in' : 'Use when the date of birth is not known'}
            error={errors.ageYears?.message}
          >
            {(props) => (
              <Input inputMode="numeric" disabled={hasDateOfBirth} {...props} {...register('ageYears')} />
            )}
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Address</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4 sm:grid-cols-2">
          <Field label="Address" error={errors.address?.message} className="sm:col-span-2">
            {(props) => <Input autoComplete="off" {...props} {...register('address')} />}
          </Field>
          <Field label="City" error={errors.city?.message}>
            {(props) => <Input autoComplete="off" {...props} {...register('city')} />}
          </Field>
          <Field label="PIN code" error={errors.pincode?.message}>
            {(props) => (
              <Input inputMode="numeric" maxLength={6} autoComplete="off" {...props} {...register('pincode')} />
            )}
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Medical</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4 sm:grid-cols-2">
          <Field label="Blood group" error={errors.bloodGroup?.message}>
            {(props) => (
              <Select {...props} {...register('bloodGroup')}>
                <option value="">Not known</option>
                {BLOOD_GROUPS.map((group) => (
                  <option key={group} value={group}>
                    {group}
                  </option>
                ))}
              </Select>
            )}
          </Field>
          <Field label="Allergies" hint="For example: penicillin, sulfa drugs" error={errors.allergies?.message}>
            {(props) => <Input autoComplete="off" {...props} {...register('allergies')} />}
          </Field>
          <Field label="Medical notes" error={errors.medicalNotes?.message} className="sm:col-span-2">
            {(props) => <Textarea rows={3} {...props} {...register('medicalNotes')} />}
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardContent>
          <label className="flex cursor-pointer items-start gap-3">
            <input
              type="checkbox"
              className="mt-0.5 size-5 shrink-0 rounded border-input accent-primary"
              {...register('whatsappOptIn')}
            />
            <span>
              <span className="block text-sm font-medium">Patient agrees to WhatsApp reminders</span>
              <span className="block text-sm text-muted-foreground">
                Tick only if the patient has said yes to appointment and follow-up reminders on this number.
              </span>
            </span>
          </label>
        </CardContent>
      </Card>

      <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <Link to={cancelTo} className={buttonVariants({ variant: 'outline' })}>
          Cancel
        </Link>
        <Button type="submit" disabled={isSubmitting}>
          {isSubmitting && <Loader2 className="animate-spin" aria-hidden="true" />}
          {isSubmitting ? 'Saving…' : submitLabel}
        </Button>
      </div>
    </form>
  )
}

/** The banner above the form for a failed save. Field errors are shown on the fields instead. */
function SaveError({ error }: { error: unknown }) {
  if (!error) return null

  if (error instanceof ApiError && error.code === 'DUPLICATE_PATIENT' && error.existingPatient) {
    const existing = error.existingPatient
    return (
      <Alert tone="warning" title="This patient is already registered">
        <p>
          {existing.fullName} ({existing.patientCode}) has the same details.{' '}
          <Link to={`/patients/${existing.id}`} className="font-medium text-primary underline underline-offset-2">
            Open the existing record
          </Link>
        </p>
      </Alert>
    )
  }

  if (error instanceof ApiError && error.status === 400 && error.fieldErrors.length > 0) {
    const unplaced = error.fieldErrors.filter((fieldError) => !FORM_FIELDS.has(fieldError.field))
    return (
      <Alert title="Please correct the highlighted fields">
        {unplaced.length > 0 && (
          <ul className="list-disc pl-5">
            {unplaced.map((fieldError) => (
              <li key={fieldError.field}>{fieldError.message}</li>
            ))}
          </ul>
        )}
      </Alert>
    )
  }

  return <Alert title="The patient could not be saved">{errorMessage(error)}</Alert>
}
