import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { RecallsPage } from '@/pages/RecallsPage'
import { addDays } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { listDoctors } from '@/services/appointments'
import type { UserInfo } from '@/services/auth'
import { ApiError } from '@/services/http'
import {
  completeRecall,
  getRecallDashboard,
  listContacts,
  recordContact,
  reopenRecall,
  snoozeRecall,
  type RecallDashboard,
  type RecallRow,
} from '@/services/recalls'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO } from '@/test/fixtures'
import { renderPage } from '@/test/render'

const auth = vi.hoisted(() => ({ user: null as unknown }))

vi.mock('@/hooks/useAuth', () => ({
  useAuth: () => ({ user: auth.user, sessionEnd: null, login: vi.fn(), logout: vi.fn() }),
}))

vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  listDoctors: vi.fn(),
}))

vi.mock('@/services/recalls', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/recalls')>()),
  getRecallDashboard: vi.fn(),
  listContacts: vi.fn(),
  recordContact: vi.fn(),
  snoozeRecall: vi.fn(),
  completeRecall: vi.fn(),
  reopenRecall: vi.fn(),
}))

vi.mock('@/services/treatmentChecks', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/treatmentChecks')>()),
  getTreatmentChecks: vi.fn(() =>
    Promise.resolve({
      enabled: false,
      whatsappEnabled: true,
      counts: { asked: 0, better: 0, same: 0, worse: 0 },
      attention: [],
    }),
  ),
}))

const dashboardMock = vi.mocked(getRecallDashboard)
const listDoctorsMock = vi.mocked(listDoctors)

const receptionist: UserInfo = {
  id: 'a0000000-0001-4000-8000-000000000002',
  fullName: 'Reception Alpha',
  role: 'RECEPTIONIST',
  owner: false,
  clinicId: 'a0000000-0000-4000-8000-000000000001',
  clinicName: 'Synthetic Clinic A',
}

/** A synthetic patient row. */
function row(overrides: Partial<RecallRow> = {}): RecallRow {
  return {
    patientId: 'patient-asha',
    patientName: 'Asha Synthetic',
    patientCode: 'P-000001',
    phone: '+910000000111',
    doctorId: DOCTOR_ALPHA.id,
    doctorName: DOCTOR_ALPHA.fullName,
    lastVisit: '2027-02-13',
    recallId: 'recall-1',
    appointmentId: 'visit-1',
    followUpDate: '2027-03-05',
    instructions: 'Bring the blood test report.',
    reminderDaysBefore: 1,
    daysOverdue: 10,
    status: 'OVERDUE',
    doNotContact: false,
    reminderStatus: 'PENDING',
    reminderScheduledAt: '2027-03-04T04:30:00Z',
    reminderSentAt: null,
    snoozedUntil: null,
    closedByStaff: false,
    lastContactAt: null,
    lastContactOutcome: null,
    contactCount: 0,
    ...overrides,
  }
}

const noFollowUp = row({
  patientId: 'patient-chitra',
  patientName: 'Chitra Synthetic',
  patientCode: 'P-000003',
  phone: '+910000000113',
  recallId: null,
  appointmentId: null,
  followUpDate: null,
  instructions: null,
  reminderDaysBefore: null,
  daysOverdue: 0,
  status: 'NO_FOLLOW_UP',
  doNotContact: true,
  reminderStatus: null,
  reminderScheduledAt: null,
})

function dashboard(items: RecallRow[], overrides: Partial<RecallDashboard> = {}): RecallDashboard {
  return {
    summary: { withFollowUp: 12, withoutFollowUpDate: 3, overdue: 4, futureFollowUps: 6, doNotContact: 2 },
    items,
    page: 0,
    size: 20,
    totalItems: items.length,
    totalPages: items.length === 0 ? 0 : 1,
    ...overrides,
  }
}

function lastParams() {
  return dashboardMock.mock.calls.at(-1)![0]
}

function renderRecalls() {
  return renderPage(<RecallsPage />, { route: '/recalls', path: '/recalls' })
}

beforeEach(() => {
  auth.user = receptionist
  dashboardMock.mockReset()
  vi.mocked(listContacts).mockReset().mockResolvedValue([])
  vi.mocked(recordContact).mockReset().mockResolvedValue({})
  vi.mocked(snoozeRecall).mockReset().mockResolvedValue({})
  vi.mocked(completeRecall).mockReset().mockResolvedValue({})
  vi.mocked(reopenRecall).mockReset().mockResolvedValue({})
  listDoctorsMock.mockReset()
  listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA, DOCTOR_ALPHA_TWO])
  dashboardMock.mockResolvedValue(dashboard([row(), noFollowUp]))
})

describe('RecallsPage', () => {
  it('shows the heading, the clinic, and the five figures from the server', async () => {
    renderRecalls()

    expect(screen.getByRole('heading', { level: 1, name: 'Patient Follow-Ups' })).toBeInTheDocument()
    expect(screen.getByLabelText('Clinic')).toHaveDisplayValue('Synthetic Clinic A')

    const figure = (label: string) => screen.getByText(label, { selector: 'dt' }).parentElement as HTMLElement
    await waitFor(() => expect(figure('Patients with Follow-up')).toHaveTextContent('12'))
    expect(figure('Patients without Follow-up Date')).toHaveTextContent('3')
    expect(figure('Overdue')).toHaveTextContent('4')
    expect(figure('Future Follow-ups')).toHaveTextContent('6')
    expect(figure('Do Not Contact')).toHaveTextContent('2')
  })

  it('lists each patient with number, doctor, dates, days overdue, status and actions', async () => {
    renderRecalls()

    const overdue = (await screen.findByRole('rowheader', { name: /Asha Synthetic/ })).closest('tr') as HTMLElement
    expect(overdue).toHaveTextContent('P-000001')
    expect(overdue).toHaveTextContent('00000 00111')
    expect(overdue).toHaveTextContent(DOCTOR_ALPHA.fullName)
    expect(overdue).toHaveTextContent('13 Feb 2027')
    expect(overdue).toHaveTextContent('5 Mar 2027')
    expect(overdue).toHaveTextContent('Bring the blood test report.')
    expect(within(overdue).getByText('10')).toBeInTheDocument()
    expect(within(overdue).getByText('Overdue')).toBeInTheDocument()
    expect(within(overdue).getByText('Scheduled')).toBeInTheDocument()
    expect(within(overdue).getByRole('link', { name: 'View patient: Asha Synthetic' })).toHaveAttribute(
      'href',
      '/patients/patient-asha',
    )
    expect(within(overdue).getByRole('link', { name: 'Book appointment: Asha Synthetic' })).toHaveAttribute(
      'href',
      `/appointments/new?patientId=patient-asha&doctorId=${DOCTOR_ALPHA.id}`,
    )

    const none = screen.getByRole('rowheader', { name: /Chitra Synthetic/ }).closest('tr') as HTMLElement
    expect(within(none).getByText('No follow-up date')).toBeInTheDocument()
    expect(within(none).getByText('Do not contact')).toBeInTheDocument()
  })

  it('shows where each WhatsApp reminder stands', async () => {
    dashboardMock.mockResolvedValue(
      dashboard([
        row({ patientId: 'p1', patientName: 'Sent Synthetic', reminderStatus: 'DELIVERED', reminderSentAt: '2027-03-04T04:30:00Z' }),
        row({ patientId: 'p2', patientName: 'Failed Synthetic', reminderStatus: 'FAILED' }),
        row({ patientId: 'p3', patientName: 'Withdrawn Synthetic', reminderStatus: 'CANCELLED' }),
        row({ patientId: 'p4', patientName: 'Silent Synthetic', reminderStatus: null, doNotContact: true }),
      ]),
    )
    renderRecalls()

    const rowOf = async (name: string) =>
      (await screen.findByRole('rowheader', { name: new RegExp(name) })).closest('tr') as HTMLElement
    expect(within(await rowOf('Sent Synthetic')).getByText('Delivered')).toBeInTheDocument()
    expect(within(await rowOf('Failed Synthetic')).getByText('Failed')).toBeInTheDocument()
    expect(within(await rowOf('Withdrawn Synthetic')).getByText('Not sent')).toBeInTheDocument()
    expect(within(await rowOf('Silent Synthetic')).getByText('No consent')).toBeInTheDocument()
  })

  it('asks the server for the most overdue first, twenty to a page', async () => {
    renderRecalls()

    await waitFor(() => expect(dashboardMock).toHaveBeenCalled())
    expect(lastParams()).toMatchObject({
      category: 'ALL',
      sort: 'daysOverdue',
      direction: 'desc',
      page: 0,
      size: 20,
      from: '',
      to: '',
      doctorId: '',
      query: '',
    })
  })

  it('filters by category pill and marks the chosen one', async () => {
    const user = userEvent.setup()
    renderRecalls()

    const pills = screen.getByRole('group', { name: 'Category' })
    expect(within(pills).getByRole('button', { name: 'All patients' })).toHaveAttribute('aria-pressed', 'true')

    await user.click(within(pills).getByRole('button', { name: 'Overdue' }))

    await waitFor(() => expect(lastParams().category).toBe('OVERDUE'))
    expect(within(pills).getByRole('button', { name: 'Overdue' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(pills).getByRole('button', { name: 'All patients' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('applies the date range, doctor, status, days overdue and search', async () => {
    const user = userEvent.setup()
    renderRecalls()
    await screen.findByRole('rowheader', { name: /Asha Synthetic/ })

    fireEvent.change(screen.getByLabelText('Follow-up from'), { target: { value: '2027-03-01' } })
    fireEvent.change(screen.getByLabelText('Follow-up to'), { target: { value: '2027-03-31' } })
    const panel = screen.getByRole('region', { name: 'Advanced filters' })
    await user.selectOptions(await within(panel).findByLabelText('Doctor'), DOCTOR_ALPHA_TWO.id)
    await user.selectOptions(within(panel).getByLabelText('Follow-up status'), 'UPCOMING')
    await user.type(within(panel).getByLabelText('Overdue by at least (days)'), '7')
    await user.type(within(panel).getByLabelText('Search'), 'asha')

    await waitFor(() =>
      expect(lastParams()).toMatchObject({
        from: '2027-03-01',
        to: '2027-03-31',
        doctorId: DOCTOR_ALPHA_TWO.id,
        status: 'UPCOMING',
        minDaysOverdue: '7',
        query: 'asha',
      }),
    )

    await user.click(within(panel).getByRole('button', { name: 'Clear filters' }))
    await waitFor(() => expect(lastParams()).toMatchObject({ from: '', doctorId: '', status: '', query: '' }))
  })

  it('sorts by a column and reverses on a second click', async () => {
    const user = userEvent.setup()
    renderRecalls()
    await screen.findByRole('rowheader', { name: /Asha Synthetic/ })

    await user.click(screen.getByRole('button', { name: 'Patient' }))
    await waitFor(() => expect(lastParams()).toMatchObject({ sort: 'patient', direction: 'asc' }))
    expect(screen.getByRole('columnheader', { name: 'Patient' })).toHaveAttribute('aria-sort', 'ascending')

    await user.click(screen.getByRole('button', { name: 'Patient' }))
    await waitFor(() => expect(lastParams()).toMatchObject({ sort: 'patient', direction: 'desc' }))
  })

  it('pages through the list and changes the page size', async () => {
    dashboardMock.mockResolvedValue(dashboard([row()], { totalItems: 45, totalPages: 3 }))
    const user = userEvent.setup()
    renderRecalls()

    expect(await screen.findByText('Page 1 of 3')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    await waitFor(() => expect(lastParams().page).toBe(1))

    await user.selectOptions(screen.getByLabelText('Rows per page'), '50')
    await waitFor(() => expect(lastParams()).toMatchObject({ size: 50, page: 0 }))
  })

  it('says so when nothing matches, and when the list cannot be loaded', async () => {
    dashboardMock.mockResolvedValue(dashboard([]))
    const first = renderRecalls()
    expect(await screen.findByText('No patients to follow up yet')).toBeInTheDocument()
    first.unmount()

    dashboardMock.mockRejectedValue(new ApiError(500, 'The server is unavailable'))
    renderRecalls()
    expect(await screen.findByText('The follow-ups could not be loaded')).toBeInTheDocument()
  })
})

describe('working a recall', () => {
  async function open(button: string, dialog: string) {
    const user = userEvent.setup()
    renderRecalls()
    await user.click(await screen.findByRole('button', { name: button }))
    return { user, dialog: await screen.findByRole('dialog', { name: dialog }) }
  }
  const closed = () => waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())

  it('records a contact, needs an outcome, shows the history and refreshes the list', async () => {
    vi.mocked(listContacts).mockResolvedValue([
      {
        id: 'c1',
        channel: 'PHONE',
        outcome: 'NO_ANSWER',
        note: 'Rang twice',
        contactedBy: 'Reception Alpha',
        contactedAt: '2027-03-10T05:00:00Z',
      },
    ])
    const { user, dialog } = await open('Record contact: Asha Synthetic', 'Record contact')
    expect(await within(dialog).findByText('Rang twice')).toBeInTheDocument()

    await user.click(within(dialog).getByRole('button', { name: 'Save contact' }))
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Choose what came of it')
    expect(recordContact).not.toHaveBeenCalled()

    const loads = dashboardMock.mock.calls.length
    await user.selectOptions(within(dialog).getByLabelText('Contacted by'), 'WHATSAPP')
    await user.selectOptions(within(dialog).getByLabelText('Outcome'), 'WILL_COME')
    await user.type(within(dialog).getByLabelText(/Note/), ' Prefers mornings ')
    await user.click(within(dialog).getByRole('button', { name: 'Save contact' }))

    await closed()
    expect(recordContact).toHaveBeenCalledWith('recall-1', {
      channel: 'WHATSAPP',
      outcome: 'WILL_COME',
      note: 'Prefers mornings',
    })
    await waitFor(() => expect(dashboardMock.mock.calls.length).toBeGreaterThan(loads))
  })

  it('snoozes until the chosen date', async () => {
    const { user, dialog } = await open('Snooze: Asha Synthetic', 'Snooze recall')
    await user.click(within(dialog).getByRole('button', { name: '3 days' }))
    await user.click(within(dialog).getByRole('button', { name: 'Snooze' }))
    await closed()
    expect(snoozeRecall).toHaveBeenCalledWith('recall-1', addDays(todayIsoDate(), 3))
  })

  it('marks completed, and keeps the dialog open with the reason if refused', async () => {
    vi.mocked(completeRecall).mockRejectedValueOnce(new ApiError(409, 'This recall is already completed.'))
    const { user, dialog } = await open('Mark completed: Asha Synthetic', 'Mark recall completed?')
    await user.click(within(dialog).getByRole('button', { name: 'Mark completed' }))
    expect(await within(dialog).findByText('This recall is already completed.')).toBeInTheDocument()

    await user.click(within(dialog).getByRole('button', { name: 'Mark completed' }))
    await closed()
    expect(completeRecall).toHaveBeenLastCalledWith('recall-1', null)
  })

  it('offers only the actions that fit the status', async () => {
    dashboardMock.mockResolvedValue(
      dashboard([
        row({ patientId: 'p1', patientName: 'Snoozed Synthetic', status: 'SNOOZED', snoozedUntil: '2027-03-20' }),
        row({ patientId: 'p2', patientName: 'Closed Synthetic', status: 'COMPLETED', closedByStaff: true }),
        row({ patientId: 'p3', patientName: 'Returned Synthetic', status: 'COMPLETED' }),
        row({ patientId: 'p4', patientName: 'Booked Synthetic', status: 'BOOKED' }),
        noFollowUp,
      ]),
    )
    const user = userEvent.setup()
    renderRecalls()
    await screen.findByRole('rowheader', { name: /Snoozed Synthetic/ })
    const buttons = (name: string) =>
      within(screen.getByRole('rowheader', { name: new RegExp(name) }).closest('tr') as HTMLElement)
        .queryAllByRole('button')
        .map((button) => button.textContent)
    expect(buttons('Snoozed Synthetic')).toEqual(['Contact', 'Snooze', 'Complete', 'Reopen'])
    expect(buttons('Closed Synthetic')).toEqual(['Contact', 'Reopen'])
    expect(buttons('Returned Synthetic')).toEqual(['Contact'])
    expect(buttons('Booked Synthetic')).toEqual(['Contact', 'Complete'])
    expect(buttons('Chitra Synthetic')).toEqual([])

    await user.click(screen.getByRole('button', { name: 'Reopen: Closed Synthetic' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Reopen' }))
    await closed()
    expect(reopenRecall).toHaveBeenCalledWith('recall-1')
  })
})
