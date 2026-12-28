import { UserPlus, Users } from 'lucide-react'
import { useState, type FormEvent } from 'react'

import { PageHeader } from '@/components/PageHeader'
import { Alert, EmptyState, ErrorState } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { ConfirmDialog, Dialog } from '@/components/ui/dialog'
import { Field } from '@/components/ui/field'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { Table, TableBody, TableCell, TableHead, TableHeaderCell, TableRow } from '@/components/ui/table'
import { useClinic } from '@/hooks/useClinic'
import { useCreateStaff, useResetStaffPassword, useSetStaffActive, useStaff } from '@/hooks/useStaff'
import { formatDateTime } from '@/lib/format'
import { ROLE_LABELS } from '@/lib/navigation'
import { formatPhone, isValidIndianMobile } from '@/lib/phone'
import type { Role } from '@/services/auth'
import { ApiError, errorMessage } from '@/services/http'
import { MAX_PASSWORD_LENGTH, MIN_PASSWORD_LENGTH, type NewStaffInput, type StaffMember } from '@/services/staff'

type Open =
  | { kind: 'add' }
  | { kind: 'password'; member: StaffMember }
  | { kind: 'active'; member: StaffMember }
  | null

/**
 * Who can sign in to this clinic. The clinic owner adds doctors and
 * receptionists, gives them a first password, resets a forgotten one, and
 * deactivates someone who has left. Nobody is deleted, so their name stays on
 * the records they handled.
 */
export function StaffPage() {
  const staff = useStaff()
  const clinic = useClinic()
  const setActive = useSetStaffActive()
  const [open, setOpen] = useState<Open>(null)
  const [notice, setNotice] = useState<string | null>(null)

  function done(message: string) {
    setOpen(null)
    setNotice(message)
  }

  return (
    <div className="mx-auto max-w-4xl">
      <PageHeader
        title="Staff"
        description="The people who can sign in to this clinic. Each signs in with their own mobile number and password."
        actions={
          <Button
            onClick={() => {
              setNotice(null)
              setOpen({ kind: 'add' })
            }}
          >
            <UserPlus aria-hidden="true" />
            Add staff
          </Button>
        }
      />

      {notice && (
        <p role="status" className="mb-4 rounded-md border border-success/30 bg-success-soft px-4 py-3 text-sm text-success">
          {notice}
        </p>
      )}

      <Card>
        {staff.isPending ? (
          <div role="status" aria-label="Loading staff" className="space-y-2 p-4">
            <Skeleton className="h-10" />
            <Skeleton className="h-10" />
            <Skeleton className="h-10" />
          </div>
        ) : staff.isError ? (
          <ErrorState
            title="The staff list could not be loaded"
            message={errorMessage(staff.error)}
            onRetry={() => void staff.refetch()}
          />
        ) : staff.data.length === 0 ? (
          <EmptyState icon={Users} title="No staff yet" description="Add the people who work at this clinic." />
        ) : (
          <Table>
            <TableHead>
              <TableRow>
                <TableHeaderCell>Name</TableHeaderCell>
                <TableHeaderCell>Mobile number</TableHeaderCell>
                <TableHeaderCell>Role</TableHeaderCell>
                <TableHeaderCell>Last signed in</TableHeaderCell>
                <TableHeaderCell>
                  <span className="sr-only">Actions</span>
                </TableHeaderCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {staff.data.map((member) => (
                <TableRow key={member.id}>
                  <TableHeaderCell scope="row">
                    <span className={member.active ? undefined : 'text-muted-foreground'}>{member.fullName}</span>
                    {!member.active && (
                      <Badge variant="neutral" className="ml-2">
                        Deactivated
                      </Badge>
                    )}
                  </TableHeaderCell>
                  <TableCell className="whitespace-nowrap">{formatPhone(member.phone)}</TableCell>
                  <TableCell className="whitespace-nowrap">
                    {ROLE_LABELS[member.role]}
                    {member.owner && (
                      <Badge variant="primary" className="ml-2">
                        Owner
                      </Badge>
                    )}
                  </TableCell>
                  <TableCell className="whitespace-nowrap text-muted-foreground">
                    {member.lastLoginAt ? formatDateTime(member.lastLoginAt) : 'Never'}
                  </TableCell>
                  <TableCell>
                    <div className="flex justify-end gap-2">
                      <Button
                        variant="outline"
                        size="sm"
                        aria-label={`Reset password for ${member.fullName}`}
                        onClick={() => {
                          setNotice(null)
                          setOpen({ kind: 'password', member })
                        }}
                      >
                        Reset password
                      </Button>
                      {!member.owner && (
                        <Button
                          variant="outline"
                          size="sm"
                          aria-label={`${member.active ? 'Deactivate' : 'Reactivate'} ${member.fullName}`}
                          onClick={() => {
                            setNotice(null)
                            setActive.reset()
                            setOpen({ kind: 'active', member })
                          }}
                        >
                          {member.active ? 'Deactivate' : 'Reactivate'}
                        </Button>
                      )}
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Card>

      {open?.kind === 'add' && (
        <AddStaffDialog
          allowTestRange={clinic.data?.demoMode ?? false}
          onClose={() => setOpen(null)}
          onCreated={(member) => done(`${member.fullName} can now sign in with ${formatPhone(member.phone)}.`)}
        />
      )}
      {open?.kind === 'password' && (
        <ResetPasswordDialog
          member={open.member}
          onClose={() => setOpen(null)}
          onDone={() => done(`The password for ${open.member.fullName} was changed.`)}
        />
      )}
      {open?.kind === 'active' && (
        <ConfirmDialog
          title={open.member.active ? `Deactivate ${open.member.fullName}?` : `Reactivate ${open.member.fullName}?`}
          body={
            <>
              {open.member.active
                ? 'They will no longer be able to sign in. Their past appointments and prescriptions are kept, and you can reactivate them later.'
                : 'They will be able to sign in again with their mobile number and password.'}
              {setActive.isError && (
                <span role="alert" className="mt-2 block text-destructive">
                  {errorMessage(setActive.error)}
                </span>
              )}
            </>
          }
          confirmLabel={open.member.active ? 'Deactivate' : 'Reactivate'}
          cancelLabel="Cancel"
          destructive={open.member.active}
          busy={setActive.isPending}
          onCancel={() => setOpen(null)}
          onConfirm={() =>
            setActive.mutate(
              { id: open.member.id, active: !open.member.active },
              {
                onSuccess: () =>
                  done(
                    open.member.active
                      ? `${open.member.fullName} can no longer sign in.`
                      : `${open.member.fullName} can sign in again.`,
                  ),
              },
            )
          }
        />
      )}
    </div>
  )
}

interface NewStaffValues {
  fullName: string
  phone: string
  role: Role
  password: string
  qualification: string
  specialization: string
  registrationNo: string
}

type NewStaffErrors = Partial<Record<keyof NewStaffValues, string>>

function passwordProblem(password: string): string | undefined {
  if (password.length < MIN_PASSWORD_LENGTH || password.length > MAX_PASSWORD_LENGTH) {
    return `Password must be ${MIN_PASSWORD_LENGTH} to ${MAX_PASSWORD_LENGTH} characters`
  }
  return undefined
}

/** Client-side checks, mirroring the server. Returns one message per field with a problem. */
export function validateNewStaff(values: NewStaffValues, allowTestRange: boolean): NewStaffErrors {
  const errors: NewStaffErrors = {}
  if (!values.fullName.trim()) errors.fullName = 'Name is required'
  if (!isValidIndianMobile(values.phone, allowTestRange)) errors.phone = 'Enter a valid 10-digit Indian mobile number'
  const password = passwordProblem(values.password)
  if (password) errors.password = password
  return errors
}

function AddStaffDialog({
  allowTestRange,
  onClose,
  onCreated,
}: {
  allowTestRange: boolean
  onClose: () => void
  onCreated: (member: StaffMember) => void
}) {
  const create = useCreateStaff()
  const [values, setValues] = useState<NewStaffValues>({
    fullName: '',
    phone: '',
    role: 'RECEPTIONIST',
    password: '',
    qualification: '',
    specialization: '',
    registrationNo: '',
  })
  const [errors, setErrors] = useState<NewStaffErrors>({})
  const [showPassword, setShowPassword] = useState(false)

  const text = (field: keyof NewStaffValues) => ({
    value: values[field],
    autoComplete: 'off',
    onChange: (event: { target: { value: string } }) =>
      setValues((current) => ({ ...current, [field]: event.target.value })),
  })

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    const problems = validateNewStaff(values, allowTestRange)
    setErrors(problems)
    if (Object.keys(problems).length > 0) return
    const blank = (value: string) => (value.trim() === '' ? null : value.trim())
    const doctor = values.role === 'DOCTOR'
    const input: NewStaffInput = {
      fullName: values.fullName.trim(),
      phone: values.phone.trim(),
      role: values.role,
      password: values.password,
      qualification: doctor ? blank(values.qualification) : null,
      specialization: doctor ? blank(values.specialization) : null,
      registrationNo: doctor ? blank(values.registrationNo) : null,
    }
    create.mutate(input, {
      onSuccess: (member) => onCreated(member as StaffMember),
      onError: (error) => {
        if (error instanceof ApiError) {
          setErrors(Object.fromEntries(error.fieldErrors.map((fieldError) => [fieldError.field, fieldError.message])))
        }
      },
    })
  }

  const formId = 'add-staff-form'
  return (
    <Dialog
      title="Add staff"
      description="They sign in with this mobile number and the password you set here. Tell them the password yourself."
      size="md"
      onClose={onClose}
      dismissable={!create.isPending}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={create.isPending}>
            Cancel
          </Button>
          <Button type="submit" form={formId} disabled={create.isPending}>
            {create.isPending ? 'Adding…' : 'Add staff'}
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate className="grid gap-4 sm:grid-cols-2">
        {create.isError && !(create.error instanceof ApiError && create.error.fieldErrors.length > 0) && (
          <div className="sm:col-span-2">
            <Alert title="The staff member was not added">{errorMessage(create.error)}</Alert>
          </div>
        )}
        <Field label="Full name" required error={errors.fullName} className="sm:col-span-2">
          {(props) => <Input maxLength={120} {...props} {...text('fullName')} />}
        </Field>
        <Field label="Mobile number" required hint="10 digits. This is their sign-in." error={errors.phone}>
          {(props) => <Input type="tel" inputMode="numeric" {...props} {...text('phone')} />}
        </Field>
        <Field label="Role" required error={errors.role}>
          {(props) => (
            <Select
              {...props}
              value={values.role}
              onChange={(event) => setValues((current) => ({ ...current, role: event.target.value as Role }))}
            >
              <option value="RECEPTIONIST">{ROLE_LABELS.RECEPTIONIST}</option>
              <option value="DOCTOR">{ROLE_LABELS.DOCTOR}</option>
            </Select>
          )}
        </Field>
        <Field
          label="Password"
          required
          hint={`At least ${MIN_PASSWORD_LENGTH} characters`}
          error={errors.password}
          className="sm:col-span-2"
        >
          {(props) => (
            <Input
              type={showPassword ? 'text' : 'password'}
              maxLength={MAX_PASSWORD_LENGTH}
              {...props}
              {...text('password')}
              autoComplete="new-password"
            />
          )}
        </Field>
        <ShowPassword checked={showPassword} onChange={setShowPassword} className="sm:col-span-2" />
        {values.role === 'DOCTOR' && (
          <>
            <Field label="Qualification" error={errors.qualification}>
              {(props) => <Input maxLength={120} {...props} {...text('qualification')} />}
            </Field>
            <Field label="Speciality" error={errors.specialization}>
              {(props) => <Input maxLength={120} {...props} {...text('specialization')} />}
            </Field>
            <Field
              label="Registration number"
              hint="Needed before this doctor can sign a prescription. Can be added later in Clinic profile."
              error={errors.registrationNo}
              className="sm:col-span-2"
            >
              {(props) => <Input maxLength={60} {...props} {...text('registrationNo')} />}
            </Field>
          </>
        )}
      </form>
    </Dialog>
  )
}

/** Lets the person typing check a new password for typos before it is saved. */
function ShowPassword({
  checked,
  onChange,
  className,
}: {
  checked: boolean
  onChange: (checked: boolean) => void
  className?: string
}) {
  return (
    <label className={`flex items-center gap-2 text-sm ${className ?? ''}`}>
      <input type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} />
      Show what I typed
    </label>
  )
}

function ResetPasswordDialog({
  member,
  onClose,
  onDone,
}: {
  member: StaffMember
  onClose: () => void
  onDone: () => void
}) {
  const reset = useResetStaffPassword()
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | undefined>()
  const [showPassword, setShowPassword] = useState(false)

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    const problem = passwordProblem(password)
    setError(problem)
    if (problem) return
    reset.mutate(
      { id: member.id, password },
      {
        onSuccess: onDone,
        onError: (failure) => setError(errorMessage(failure)),
      },
    )
  }

  const formId = 'reset-password-form'
  return (
    <Dialog
      title="Reset password"
      description={`${member.fullName} will sign in with the new password. This also unlocks the login after failed attempts.`}
      onClose={onClose}
      dismissable={!reset.isPending}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={reset.isPending}>
            Cancel
          </Button>
          <Button type="submit" form={formId} disabled={reset.isPending}>
            {reset.isPending ? 'Saving…' : 'Set new password'}
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate>
        <Field label="New password" required hint={`At least ${MIN_PASSWORD_LENGTH} characters`} error={error}>
          {(props) => (
            <Input
              type={showPassword ? 'text' : 'password'}
              maxLength={MAX_PASSWORD_LENGTH}
              autoComplete="new-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              {...props}
            />
          )}
        </Field>
        <ShowPassword checked={showPassword} onChange={setShowPassword} className="mt-3" />
      </form>
    </Dialog>
  )
}
