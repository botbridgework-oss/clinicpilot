import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { canOpen } from '@/lib/navigation'
import { StaffPage, validateNewStaff } from '@/pages/StaffPage'
import { getClinic } from '@/services/clinic'
import { ApiError } from '@/services/http'
import { createStaff, listStaff, resetStaffPassword, setStaffActive, type StaffMember } from '@/services/staff'
import { renderPage } from '@/test/render'

vi.mock('@/services/staff', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/staff')>()),
  listStaff: vi.fn(),
  createStaff: vi.fn(),
  setStaffActive: vi.fn(),
  resetStaffPassword: vi.fn(),
}))
vi.mock('@/services/clinic', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/clinic')>()),
  getClinic: vi.fn(),
}))

const listMock = vi.mocked(listStaff)
const createMock = vi.mocked(createStaff)
const activeMock = vi.mocked(setStaffActive)
const passwordMock = vi.mocked(resetStaffPassword)

const base = { qualification: null, specialization: null, registrationNo: null, lastLoginAt: null }
const owner: StaffMember = { ...base, id: 'd1', fullName: 'Dr. Test Alpha', phone: '+919000000001', role: 'DOCTOR', owner: true, active: true }
const reception: StaffMember = { ...base, id: 'r1', fullName: 'Reception Alpha', phone: '+919000000002', role: 'RECEPTIONIST', owner: false, active: true }

function row(name: string) {
  return within(screen.getByRole('rowheader', { name: new RegExp(name) }).closest('tr') as HTMLElement)
}

beforeEach(() => {
  for (const mock of [listMock, createMock, activeMock, passwordMock]) mock.mockReset()
  listMock.mockResolvedValue([owner, reception])
  vi.mocked(getClinic).mockResolvedValue({ demoMode: false } as Awaited<ReturnType<typeof getClinic>>)
})

describe('StaffPage', () => {
  it('lists staff, and the owner cannot be deactivated', async () => {
    renderPage(<StaffPage />)

    expect(await screen.findByRole('rowheader', { name: /Reception Alpha/ })).toBeInTheDocument()
    expect(row('Reception Alpha').getByText('+91 90000 00002')).toBeInTheDocument()
    expect(row('Dr. Test Alpha').getByText('Owner')).toBeInTheDocument()
    expect(row('Dr. Test Alpha').queryByRole('button', { name: /Deactivate/ })).not.toBeInTheDocument()
    expect(row('Reception Alpha').getByRole('button', { name: 'Deactivate Reception Alpha' })).toBeInTheDocument()
  })

  it('adds a receptionist', async () => {
    const user = userEvent.setup()
    const added: StaffMember = { ...reception, id: 'r2', fullName: 'Reception Beta', phone: '+919812345678' }
    createMock.mockResolvedValue(added)
    renderPage(<StaffPage />)
    await screen.findByRole('rowheader', { name: /Reception Alpha/ })

    await user.click(screen.getByRole('button', { name: 'Add staff' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add staff' }))
    await user.type(dialog.getByLabelText(/Full name/), 'Reception Beta')
    await user.type(dialog.getByLabelText(/Mobile number/), '98123 45678')
    await user.type(dialog.getByLabelText(/Password/), 'a-good-password')
    await user.click(dialog.getByRole('button', { name: 'Add staff' }))

    await waitFor(() =>
      expect(createMock).toHaveBeenCalledWith({
        fullName: 'Reception Beta',
        phone: '98123 45678',
        role: 'RECEPTIONIST',
        password: 'a-good-password',
        qualification: null,
        specialization: null,
        registrationNo: null,
      }),
    )
    expect(await screen.findByRole('status')).toHaveTextContent('Reception Beta can now sign in with +91 98123 45678.')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('checks the form before sending, and shows what the server refuses', async () => {
    const user = userEvent.setup()
    createMock.mockRejectedValue(
      new ApiError(400, 'One or more fields are invalid', {
        fieldErrors: [{ field: 'phone', message: 'This mobile number already has a login' }],
      }),
    )
    renderPage(<StaffPage />)
    await screen.findByRole('rowheader', { name: /Reception Alpha/ })
    await user.click(screen.getByRole('button', { name: 'Add staff' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add staff' }))

    await user.click(dialog.getByRole('button', { name: 'Add staff' }))
    expect(dialog.getByText('Name is required')).toBeInTheDocument()
    expect(dialog.getByText('Password must be 8 to 72 characters')).toBeInTheDocument()
    expect(createMock).not.toHaveBeenCalled()

    await user.type(dialog.getByLabelText(/Full name/), 'Reception Beta')
    await user.type(dialog.getByLabelText(/Mobile number/), '9000000001')
    await user.type(dialog.getByLabelText(/Password/), 'a-good-password')
    await user.click(dialog.getByRole('button', { name: 'Add staff' }))
    expect(await dialog.findByText('This mobile number already has a login')).toBeInTheDocument()
  })

  it('asks for a doctor’s credentials only for a doctor', async () => {
    const user = userEvent.setup()
    renderPage(<StaffPage />)
    await screen.findByRole('rowheader', { name: /Reception Alpha/ })
    await user.click(screen.getByRole('button', { name: 'Add staff' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add staff' }))

    expect(dialog.queryByLabelText(/Registration number/)).not.toBeInTheDocument()
    await user.selectOptions(dialog.getByLabelText(/Role/), 'DOCTOR')
    expect(dialog.getByLabelText(/Registration number/)).toBeInTheDocument()
  })

  it('deactivates after confirmation', async () => {
    const user = userEvent.setup()
    activeMock.mockResolvedValue({ ...reception, active: false })
    renderPage(<StaffPage />)
    await screen.findByRole('rowheader', { name: /Reception Alpha/ })

    await user.click(screen.getByRole('button', { name: 'Deactivate Reception Alpha' }))
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Deactivate' }))

    await waitFor(() => expect(activeMock).toHaveBeenCalledWith('r1', false))
    expect(await screen.findByRole('status')).toHaveTextContent('Reception Alpha can no longer sign in.')
  })

  it('resets a password', async () => {
    const user = userEvent.setup()
    passwordMock.mockResolvedValue(reception)
    renderPage(<StaffPage />)
    await screen.findByRole('rowheader', { name: /Reception Alpha/ })

    await user.click(screen.getByRole('button', { name: 'Reset password for Reception Alpha' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Reset password' }))
    expect(dialog.getByLabelText(/New password/)).toHaveAttribute('type', 'password')
    await user.click(dialog.getByLabelText('Show what I typed'))
    expect(dialog.getByLabelText(/New password/)).toHaveAttribute('type', 'text')
    await user.type(dialog.getByLabelText(/New password/), 'short')
    await user.click(dialog.getByRole('button', { name: 'Set new password' }))
    expect(passwordMock).not.toHaveBeenCalled()

    await user.type(dialog.getByLabelText(/New password/), '-but-now-long')
    await user.click(dialog.getByRole('button', { name: 'Set new password' }))
    await waitFor(() => expect(passwordMock).toHaveBeenCalledWith('r1', 'short-but-now-long'))
  })
})

describe('staff rules', () => {
  it('validates a new staff member', () => {
    const valid = { fullName: 'A', phone: '9812345678', role: 'DOCTOR' as const, password: '12345678', qualification: '', specialization: '', registrationNo: '' }
    expect(validateNewStaff(valid, false)).toEqual({})
    expect(validateNewStaff({ ...valid, phone: '0000000150' }, false)).toHaveProperty('phone')
    expect(validateNewStaff({ ...valid, phone: '0000000150' }, true)).toEqual({})
  })

  it('opens staff management only for the clinic owner', () => {
    expect(canOpen('/settings/staff', 'DOCTOR', true)).toBe(true)
    expect(canOpen('/settings/staff', 'DOCTOR', false)).toBe(false)
    expect(canOpen('/settings/staff', 'RECEPTIONIST', false)).toBe(false)
    expect(canOpen('/settings/hours', 'DOCTOR', false)).toBe(true)
  })
})
