import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { MessagesPage } from '@/pages/MessagesPage'
import { ApiError } from '@/services/http'
import {
  getProviderStatus,
  listNotifications,
  retryNotification,
  type NotificationItem,
  type NotificationListParams,
} from '@/services/notifications'
import { makePage } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/notifications', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/notifications')>()),
  getProviderStatus: vi.fn(),
  listNotifications: vi.fn(),
  retryNotification: vi.fn(),
}))

const providerMock = vi.mocked(getProviderStatus)
const listMock = vi.mocked(listNotifications)
const retryMock = vi.mocked(retryNotification)

let counter = 0

/** A synthetic message. Phone numbers use the unreachable 00000 range. */
function message(overrides: Partial<NotificationItem> = {}): NotificationItem {
  counter += 1
  return {
    id: `message-${counter}`,
    type: 'APPOINTMENT_REMINDER',
    status: 'DELIVERED',
    patient: { id: 'patient-asha', patientCode: 'P-000001', fullName: 'Asha Synthetic' },
    recipientPhone: '+910000000111',
    appointmentId: 'appointment-1',
    templateName: 'appointment_reminder',
    params: ['Asha Synthetic', 'Synthetic Clinic A', 'Tue, 16 Mar 2027', '11:00 AM'],
    scheduledAt: '2027-03-15T05:30:00Z',
    attempts: 1,
    lastAttemptAt: '2027-03-15T05:30:02Z',
    sentAt: '2027-03-15T05:30:02Z',
    deliveredAt: '2027-03-15T05:30:06Z',
    readAt: null,
    errorCode: null,
    errorMessage: null,
    createdAt: '2027-03-14T05:30:00Z',
    ...overrides,
  }
}

const delivered = message()
const failed = message({
  status: 'FAILED',
  type: 'APPOINTMENT_CONFIRMATION',
  patient: { id: 'patient-ravi', patientCode: 'P-000002', fullName: 'Ravi Synthetic' },
  recipientPhone: '+910000000999',
  attempts: 4,
  sentAt: null,
  deliveredAt: null,
  errorCode: '131026',
  errorMessage: 'Message undeliverable',
})
const scheduled = message({
  status: 'PENDING',
  type: 'FOLLOW_UP',
  attempts: 0,
  lastAttemptAt: null,
  sentAt: null,
  deliveredAt: null,
})
const notSent = message({
  status: 'CANCELLED',
  attempts: 0,
  sentAt: null,
  deliveredAt: null,
  errorMessage: 'The appointment was cancelled',
})

function serve(all: NotificationItem[]) {
  listMock.mockImplementation(async (params: NotificationListParams) =>
    makePageOf(all.filter((m) => (!params.status || m.status === params.status) && (!params.type || m.type === params.type))),
  )
}

function makePageOf(items: NotificationItem[]) {
  return { ...makePage([]), items, totalItems: items.length, totalPages: items.length === 0 ? 0 : 1 }
}

function renderMessages(route = '/messages') {
  return renderPage(<MessagesPage />, { route, path: '/messages' })
}

function rowOf(name: string, statusLabel: string) {
  const row = screen
    .getAllByRole('listitem')
    .find((item) => within(item).queryByText(name) && within(item).queryByText(statusLabel))
  if (!row) throw new Error(`No row for ${name} with status ${statusLabel}`)
  return row
}

beforeEach(() => {
  providerMock.mockReset()
  listMock.mockReset()
  retryMock.mockReset()
  providerMock.mockResolvedValue({ provider: 'META', enabled: true, simulated: false })
})

describe('MessagesPage', () => {
  it('lists messages with who, what, status and when', async () => {
    serve([delivered, failed, scheduled, notSent])

    renderMessages()

    expect(await screen.findAllByRole('listitem')).toHaveLength(4)
    expect(listMock).toHaveBeenCalledWith({ status: undefined, type: undefined, page: 0, size: 20 }, expect.anything())

    const deliveredRow = rowOf('Asha Synthetic', 'Delivered')
    expect(within(deliveredRow).getByText(/Appointment reminder/)).toBeInTheDocument()
    expect(within(deliveredRow).getByText('+91 00000 00111')).toBeInTheDocument()
    expect(within(deliveredRow).getByText(/^Delivered \d/)).toBeInTheDocument()
    expect(within(deliveredRow).getByRole('link', { name: 'Asha Synthetic' })).toHaveAttribute(
      'href',
      '/patients/patient-asha',
    )

    expect(within(rowOf('Asha Synthetic', 'Scheduled')).getByText(/^Scheduled for /)).toBeInTheDocument()
    expect(within(rowOf('Asha Synthetic', 'Not sent')).getByText('The appointment was cancelled')).toBeInTheDocument()
  })

  it('shows why a message failed, and offers to send it again', async () => {
    serve([delivered, failed])

    renderMessages()

    const row = rowOf((await screen.findByText('Ravi Synthetic')).textContent ?? '', 'Failed')
    expect(row).toHaveTextContent('Failed: Message undeliverable')
    expect(row).toHaveTextContent('(code 131026)')
    expect(row).toHaveTextContent('4 attempts')
    expect(within(row).getByRole('button', { name: 'Send again: Ravi Synthetic' })).toBeEnabled()
    // Only failed messages can be sent again.
    expect(screen.getAllByRole('button', { name: /^Send again/ })).toHaveLength(1)
  })

  it('queues a failed message again and refreshes the list', async () => {
    const requeued = { ...failed, status: 'PENDING' as const, attempts: 0, errorCode: null, errorMessage: null }
    listMock.mockResolvedValueOnce(makePageOf([failed])).mockResolvedValue(makePageOf([requeued]))
    retryMock.mockResolvedValue(requeued)
    const user = userEvent.setup()

    renderMessages()
    await user.click(await screen.findByRole('button', { name: 'Send again: Ravi Synthetic' }))

    await waitFor(() => expect(retryMock).toHaveBeenCalledWith(failed.id))
    // The row itself now reads "Scheduled" (the filter list has an option with the same word).
    await waitFor(() => expect(rowOf('Ravi Synthetic', 'Scheduled')).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: /^Send again/ })).not.toBeInTheDocument()
  })

  it('says why a retry was refused', async () => {
    serve([failed])
    retryMock.mockRejectedValue(
      new ApiError(409, 'The patient has not agreed to WhatsApp messages.', { code: 'NO_CONSENT' }),
    )
    const user = userEvent.setup()

    renderMessages()
    await user.click(await screen.findByRole('button', { name: 'Send again: Ravi Synthetic' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The message was not queued again')
    expect(alert).toHaveTextContent('Ravi Synthetic: The patient has not agreed to WhatsApp messages.')
  })

  it('filters by status and by message type, keeping the filters in the URL', async () => {
    serve([delivered, failed, scheduled])
    const user = userEvent.setup()

    renderMessages()
    await screen.findAllByRole('listitem')

    await user.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'FAILED')

    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(1))
    expect(listMock).toHaveBeenLastCalledWith({ status: 'FAILED', type: undefined, page: 0, size: 20 }, expect.anything())
    expect(screen.getByTestId('location')).toHaveTextContent('/messages?status=FAILED')

    await user.selectOptions(screen.getByRole('combobox', { name: 'Message type' }), 'FOLLOW_UP')

    expect(await screen.findByRole('heading', { name: 'No messages match the filters' })).toBeInTheDocument()
    expect(listMock).toHaveBeenLastCalledWith({ status: 'FAILED', type: 'FOLLOW_UP', page: 0, size: 20 }, expect.anything())

    await user.click(screen.getByRole('button', { name: 'Clear filters' }))

    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(3))
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/messages$/)
  })

  it('reads the filters from the URL', async () => {
    serve([delivered, failed])

    renderMessages('/messages?status=FAILED&type=APPOINTMENT_CONFIRMATION')

    await screen.findByText('Ravi Synthetic')
    expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('FAILED')
    expect(listMock).toHaveBeenCalledWith(
      { status: 'FAILED', type: 'APPOINTMENT_CONFIRMATION', page: 0, size: 20 },
      expect.anything(),
    )
  })

  it('pages through the history', async () => {
    listMock.mockImplementation(async ({ page }) => ({
      items: [page === 0 ? delivered : failed],
      page,
      size: 20,
      totalItems: 21,
      totalPages: 2,
    }))
    const user = userEvent.setup()

    renderMessages()
    await screen.findByText('Asha Synthetic')
    expect(screen.getByRole('navigation', { name: 'Pagination' })).toHaveTextContent('Showing 1–20 of 21 messages')

    await user.click(screen.getByRole('button', { name: 'Next' }))

    expect(await screen.findByText('Ravi Synthetic')).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent('/messages?page=2')
  })

  it('warns when WhatsApp is not set up', async () => {
    providerMock.mockResolvedValue({ provider: 'DISABLED', enabled: false, simulated: false })
    serve([])

    renderMessages()

    expect(await screen.findByText('WhatsApp is not set up')).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: 'No messages yet' })).toBeInTheDocument()
  })

  it('makes it plain when messages are only simulated', async () => {
    providerMock.mockResolvedValue({ provider: 'MOCK', enabled: true, simulated: true })
    serve([delivered])

    renderMessages()

    const banner = await screen.findByText('Demo mode: messages are simulated')
    expect(banner.closest('[role="alert"]')).toHaveTextContent('Nothing is sent to patients.')
  })

  it('warns when live messages are redirected to the test number', async () => {
    providerMock.mockResolvedValue({ provider: 'META', enabled: true, simulated: false, testMode: true })
    serve([delivered])

    renderMessages()

    const banner = await screen.findByText('Test mode: patients are not being messaged')
    expect(banner.closest('[role="alert"]')).toHaveTextContent('sent to the test number')
  })

  it('shows no banner when WhatsApp is live', async () => {
    serve([delivered])

    renderMessages()

    await screen.findByText('Asha Synthetic')
    await waitFor(() => expect(providerMock).toHaveBeenCalled())
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows a loading state, then an error state that can retry', async () => {
    listMock.mockRejectedValueOnce(new ApiError(500, 'Something went wrong. Please try again.'))
    const user = userEvent.setup()

    renderMessages()

    expect(screen.getByRole('status', { name: 'Loading messages' })).toBeInTheDocument()
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Messages could not be loaded')

    serve([delivered])
    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('Asha Synthetic')).toBeInTheDocument()
  })
})
