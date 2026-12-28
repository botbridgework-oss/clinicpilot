import { Loader2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'

import { PageHeader } from '@/components/PageHeader'
import { Alert, ErrorState } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Field } from '@/components/ui/field'
import { Input, Select, Textarea } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useDoctors } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import { useClinic, useUpdateClinic, useUpdateDoctorCredentials } from '@/hooks/useClinic'
import { isValidIndianMobile, toNationalNumber } from '@/lib/phone'
import type { Doctor } from '@/services/appointments'
import {
  DUPLICATE_POLICIES,
  DUPLICATE_POLICY_LABELS,
  type Clinic,
  type ClinicInput,
  type DuplicatePolicy,
} from '@/services/clinic'
import { ApiError, errorMessage } from '@/services/http'

/**
 * The clinic's profile (what prints on prescriptions and goes into
 * messages) and each doctor's credentials. The clinic owner edits the
 * profile and anyone's credentials; another doctor edits only their own.
 */
export function ClinicSettingsPage() {
  const { user } = useAuth()
  const clinic = useClinic()
  const doctors = useDoctors()
  const isOwner = user?.role === 'DOCTOR' && user.owner

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader
        title="Clinic profile"
        description="These details appear on every prescription and in WhatsApp messages to patients."
      />

      {clinic.isPending ? (
        <div role="status" aria-label="Loading clinic profile" className="space-y-4">
          <Skeleton className="h-72" />
          <Skeleton className="h-40" />
        </div>
      ) : clinic.isError ? (
        <Card>
          <ErrorState
            title="The clinic profile could not be loaded"
            message={errorMessage(clinic.error)}
            onRetry={() => void clinic.refetch()}
          />
        </Card>
      ) : (
        <div className="space-y-5">
          {!isOwner && (
            <Alert tone="warning" title="View only">
              Only the clinic owner can change the clinic profile. You can update your own credentials below.
            </Alert>
          )}
          <ClinicForm key={clinic.data.id} clinic={clinic.data} canEdit={Boolean(isOwner)} />

          <Card>
            <CardHeader>
              <CardTitle>Doctors' credentials</CardTitle>
            </CardHeader>
            <CardContent className="space-y-5">
              <p className="text-sm text-muted-foreground">
                Printed under the doctor's name on prescriptions. A doctor cannot sign a prescription until their
                registration number is entered.
              </p>
              {doctors.isPending ? (
                <div role="status" aria-label="Loading doctors">
                  <Skeleton className="h-24" />
                </div>
              ) : doctors.isError ? (
                <p role="alert" className="text-sm text-destructive">
                  {errorMessage(doctors.error)}
                </p>
              ) : (
                doctors.data.map((doctor) => (
                  <CredentialsForm
                    key={doctor.id}
                    doctor={doctor}
                    canEdit={Boolean(isOwner) || doctor.id === user?.id}
                  />
                ))
              )}
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  )
}

type ClinicFormValues = Record<
  'name' | 'addressLine1' | 'addressLine2' | 'city' | 'state' | 'pincode' | 'phone' | 'email' | 'letterheadTagline' | 'prescriptionFooter',
  string
> & { patientDuplicatePolicy: DuplicatePolicy }

/** Client-side checks, mirroring the server. Returns one message per field with a problem. */
export function validateClinic(values: ClinicFormValues, demoMode: boolean): Partial<Record<keyof ClinicFormValues, string>> {
  const errors: Partial<Record<keyof ClinicFormValues, string>> = {}
  if (!values.name.trim()) errors.name = 'Clinic name is required'
  if (!values.addressLine1.trim()) errors.addressLine1 = 'Address is required'
  if (!values.city.trim()) errors.city = 'City is required'
  if (!values.state.trim()) errors.state = 'State is required'
  if (!/^[1-9][0-9]{5}$/.test(values.pincode.trim())) errors.pincode = 'PIN code must be 6 digits'
  if (!isValidIndianMobile(values.phone, demoMode)) errors.phone = 'Enter a valid 10-digit Indian mobile number'
  if (values.email.trim() && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(values.email.trim())) {
    errors.email = 'Enter a valid email address'
  }
  return errors
}

function ClinicForm({ clinic, canEdit }: { clinic: Clinic; canEdit: boolean }) {
  const update = useUpdateClinic()
  const [values, setValues] = useState<ClinicFormValues>({
    name: clinic.name,
    addressLine1: clinic.addressLine1,
    addressLine2: clinic.addressLine2 ?? '',
    city: clinic.city,
    state: clinic.state,
    pincode: clinic.pincode,
    phone: toNationalNumber(clinic.phone),
    email: clinic.email ?? '',
    letterheadTagline: clinic.letterheadTagline ?? '',
    prescriptionFooter: clinic.prescriptionFooter ?? '',
    patientDuplicatePolicy: clinic.patientDuplicatePolicy,
  })
  const [errors, setErrors] = useState<Partial<Record<keyof ClinicFormValues, string>>>({})
  const [saved, setSaved] = useState(false)

  function set<K extends keyof ClinicFormValues>(field: K, value: ClinicFormValues[K]) {
    setSaved(false)
    setValues((current) => ({ ...current, [field]: value }))
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    const problems = validateClinic(values, clinic.demoMode)
    setErrors(problems)
    if (Object.keys(problems).length > 0) return
    const blank = (text: string) => (text.trim() === '' ? null : text.trim())
    const input: ClinicInput = {
      version: clinic.version,
      name: values.name.trim(),
      addressLine1: values.addressLine1.trim(),
      addressLine2: blank(values.addressLine2),
      city: values.city.trim(),
      state: values.state.trim(),
      pincode: values.pincode.trim(),
      phone: values.phone.trim(),
      email: blank(values.email),
      letterheadTagline: blank(values.letterheadTagline),
      prescriptionFooter: blank(values.prescriptionFooter),
      patientDuplicatePolicy: values.patientDuplicatePolicy,
    }
    update.mutate(input, {
      onSuccess: () => setSaved(true),
      onError: (error) => {
        if (error instanceof ApiError) {
          setErrors(Object.fromEntries(error.fieldErrors.map((fieldError) => [fieldError.field, fieldError.message])))
        }
      },
    })
  }

  const text = (field: Exclude<keyof ClinicFormValues, 'patientDuplicatePolicy'>, props: object = {}) => ({
    value: values[field],
    disabled: !canEdit,
    autoComplete: 'off',
    onChange: (event: { target: { value: string } }) => set(field, event.target.value),
    ...props,
  })

  return (
    <form onSubmit={handleSubmit} noValidate className="space-y-5">
      {update.isError && (
        <Alert title="The clinic profile was not saved">{errorMessage(update.error)}</Alert>
      )}

      <Card>
        <CardHeader>
          <CardTitle>Clinic details</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4 sm:grid-cols-2">
          <Field label="Clinic name" required error={errors.name} className="sm:col-span-2">
            {(props) => <Input maxLength={120} {...props} {...text('name')} />}
          </Field>
          <Field label="Address" required error={errors.addressLine1} className="sm:col-span-2">
            {(props) => <Input maxLength={200} {...props} {...text('addressLine1')} />}
          </Field>
          <Field label="Address line 2" error={errors.addressLine2} className="sm:col-span-2">
            {(props) => <Input maxLength={200} {...props} {...text('addressLine2')} />}
          </Field>
          <Field label="City" required error={errors.city}>
            {(props) => <Input maxLength={80} {...props} {...text('city')} />}
          </Field>
          <Field label="State" required error={errors.state}>
            {(props) => <Input maxLength={80} {...props} {...text('state')} />}
          </Field>
          <Field label="PIN code" required error={errors.pincode}>
            {(props) => <Input inputMode="numeric" maxLength={6} {...props} {...text('pincode')} />}
          </Field>
          <Field label="Phone" required hint="Shown to patients on prescriptions and in follow-up reminders" error={errors.phone}>
            {(props) => <Input type="tel" inputMode="numeric" {...props} {...text('phone')} />}
          </Field>
          <Field label="Email" error={errors.email} className="sm:col-span-2">
            {(props) => <Input type="email" maxLength={160} {...props} {...text('email')} />}
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Prescription letterhead</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4">
          <Field label="Tagline" hint="A short line under the clinic name" error={errors.letterheadTagline}>
            {(props) => <Input maxLength={160} {...props} {...text('letterheadTagline')} />}
          </Field>
          <Field label="Footer" hint="Printed at the bottom of every page" error={errors.prescriptionFooter}>
            {(props) => <Textarea rows={2} maxLength={300} {...props} {...text('prescriptionFooter')} />}
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Patient registration</CardTitle>
        </CardHeader>
        <CardContent>
          <Field
            label="Treat a new registration as a duplicate when it has the"
            hint="A duplicate is refused, with a link to the existing patient."
          >
            {(props) => (
              <Select
                {...props}
                disabled={!canEdit}
                value={values.patientDuplicatePolicy}
                onChange={(event) => set('patientDuplicatePolicy', event.target.value as DuplicatePolicy)}
              >
                {DUPLICATE_POLICIES.map((policy) => (
                  <option key={policy} value={policy}>
                    {DUPLICATE_POLICY_LABELS[policy]}
                  </option>
                ))}
              </Select>
            )}
          </Field>
        </CardContent>
      </Card>

      {canEdit && (
        <div className="flex items-center justify-end gap-3">
          {saved && (
            <p role="status" className="text-sm text-success">
              Saved
            </p>
          )}
          <Button type="submit" disabled={update.isPending}>
            {update.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
            {update.isPending ? 'Saving…' : 'Save clinic profile'}
          </Button>
        </div>
      )}
    </form>
  )
}

function CredentialsForm({ doctor, canEdit }: { doctor: Doctor; canEdit: boolean }) {
  const update = useUpdateDoctorCredentials()
  const [qualification, setQualification] = useState(doctor.qualification ?? '')
  const [specialization, setSpecialization] = useState(doctor.specialization ?? '')
  const [registrationNo, setRegistrationNo] = useState(doctor.registrationNo ?? '')
  const [saved, setSaved] = useState(false)

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    const blank = (text: string) => (text.trim() === '' ? null : text.trim())
    update.mutate(
      {
        doctorId: doctor.id,
        credentials: {
          qualification: blank(qualification),
          specialization: blank(specialization),
          registrationNo: blank(registrationNo),
        },
      },
      { onSuccess: () => setSaved(true) },
    )
  }

  const change = (setter: (value: string) => void) => (event: { target: { value: string } }) => {
    setSaved(false)
    setter(event.target.value)
  }

  return (
    <form onSubmit={handleSubmit} noValidate aria-label={doctor.fullName} className="rounded-lg border border-border p-3">
      <p className="mb-3 text-sm font-semibold">{doctor.fullName}</p>
      {update.isError && (
        <p role="alert" className="mb-3 text-sm text-destructive">
          {errorMessage(update.error)}
        </p>
      )}
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Qualification">
          {(props) => (
            <Input maxLength={120} disabled={!canEdit} autoComplete="off" value={qualification} onChange={change(setQualification)} {...props} />
          )}
        </Field>
        <Field label="Speciality">
          {(props) => (
            <Input maxLength={120} disabled={!canEdit} autoComplete="off" value={specialization} onChange={change(setSpecialization)} {...props} />
          )}
        </Field>
        <Field label="Registration number">
          {(props) => (
            <Input maxLength={60} disabled={!canEdit} autoComplete="off" value={registrationNo} onChange={change(setRegistrationNo)} {...props} />
          )}
        </Field>
      </div>
      {canEdit && (
        <div className="mt-3 flex items-center justify-end gap-3">
          {saved && (
            <p role="status" className="text-sm text-success">
              Saved
            </p>
          )}
          <Button type="submit" variant="outline" size="sm" disabled={update.isPending}>
            {update.isPending ? 'Saving…' : 'Save credentials'}
          </Button>
        </div>
      )}
    </form>
  )
}
