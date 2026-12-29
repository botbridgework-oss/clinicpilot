import { MessageSquare, RotateCw } from 'lucide-react'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'

import { PageHeader } from '@/components/PageHeader'
import { Pagination } from '@/components/Pagination'
import { Alert, EmptyState, ErrorState } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useNotifications, useProviderStatus, useRetryNotification } from '@/hooks/useNotifications'
import { formatDateTime } from '@/lib/format'
import { formatPhone } from '@/lib/phone'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import {
  NOTIFICATION_STATUS_LABELS,
  NOTIFICATION_STATUSES,
  NOTIFICATION_TYPE_LABELS,
  NOTIFICATION_TYPES,
  type NotificationItem,
  type NotificationStatus,
  type NotificationType,
  type ProviderStatus,
} from '@/services/notifications'

const PAGE_SIZE = 20

const STATUS_VARIANTS: Record<NotificationStatus, 'neutral' | 'primary' | 'success' | 'warning' | 'danger'> = {
  PENDING: 'neutral',
  SENDING: 'primary',
  SENT: 'primary',
  DELIVERED: 'success',
  READ: 'success',
  FAILED: 'danger',
  CANCELLED: 'warning',
}

/**
 * The WhatsApp message history: what was sent to whom, whether it arrived,
 * and why it failed if it did. A failed message can be sent again from here.
 */
export function MessagesPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const statusParam = searchParams.get('status') ?? ''
  const typeParam = searchParams.get('type') ?? ''
  const status = (NOTIFICATION_STATUSES as readonly string[]).includes(statusParam)
    ? (statusParam as NotificationStatus)
    : undefined
  const type = (NOTIFICATION_TYPES as readonly string[]).includes(typeParam)
    ? (typeParam as NotificationType)
    : undefined
  const page = Math.max(Number(searchParams.get('page') ?? '1') || 1, 1) - 1

  /** Changing a filter goes back to the first page. */
  function update(changes: Record<string, string>) {
    const next = new URLSearchParams(searchParams)
    if (!('page' in changes)) next.delete('page')
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value)
      else next.delete(key)
    }
    setSearchParams(next)
  }

  const provider = useProviderStatus()
  const list = useNotifications({ status, type, page, size: PAGE_SIZE })
  const retry = useRetryNotification()
  const [retryFailure, setRetryFailure] = useState<string | null>(null)

  function handleRetry(item: NotificationItem) {
    setRetryFailure(null)
    retry.mutate(item.id, {
      onError: (error) => setRetryFailure(`${item.patient.fullName}: ${errorMessage(error)}`),
    })
  }

  const data = list.data
  const filtered = Boolean(status || type)

  return (
    <>
      <PageHeader
        title="Messages"
        description="WhatsApp confirmations and reminders sent to patients who agreed to receive them."
      />

      <ProviderBanner provider={provider.data} />

      <div className="mb-4 grid gap-2 sm:grid-cols-2 lg:max-w-xl">
        <Select aria-label="Status" value={status ?? ''} onChange={(event) => update({ status: event.target.value })}>
          <option value="">All statuses</option>
          {NOTIFICATION_STATUSES.map((value) => (
            <option key={value} value={value}>
              {NOTIFICATION_STATUS_LABELS[value]}
            </option>
          ))}
        </Select>
        <Select aria-label="Message type" value={type ?? ''} onChange={(event) => update({ type: event.target.value })}>
          <option value="">All message types</option>
          {NOTIFICATION_TYPES.map((value) => (
            <option key={value} value={value}>
              {NOTIFICATION_TYPE_LABELS[value]}
            </option>
          ))}
        </Select>
      </div>

      {retryFailure && (
        <div className="mb-4">
          <Alert title="The message was not queued again">{retryFailure}</Alert>
        </div>
      )}

      <Card className="overflow-hidden">
        {list.isPending ? (
          <div role="status" aria-label="Loading messages" className="divide-y divide-border">
            {Array.from({ length: 5 }, (_, index) => (
              <div key={index} className="space-y-2 px-4 py-4 sm:px-6">
                <Skeleton className="h-4 w-2/5" />
                <Skeleton className="h-3 w-3/5" />
              </div>
            ))}
          </div>
        ) : list.isError ? (
          <ErrorState
            title="Messages could not be loaded"
            message={errorMessage(list.error)}
            onRetry={() => void list.refetch()}
          />
        ) : data && data.items.length === 0 ? (
          filtered ? (
            <EmptyState
              icon={MessageSquare}
              title="No messages match the filters"
              description="Nothing with this status and message type."
              action={
                <Button variant="outline" onClick={() => update({ status: '', type: '' })}>
                  Clear filters
                </Button>
              }
            />
          ) : (
            <EmptyState
              icon={MessageSquare}
              title="No messages yet"
              description="A confirmation and a reminder are queued when an appointment is booked for a patient who has agreed to WhatsApp messages."
            />
          )
        ) : data ? (
          <div
            aria-busy={list.isPlaceholderData}
            className={cn('transition-opacity', list.isPlaceholderData && 'opacity-60')}
          >
            <ul className="divide-y divide-border">
              {data.items.map((item) => (
                <MessageRow
                  key={item.id}
                  item={item}
                  simulated={provider.data?.simulated ?? false}
                  retrying={retry.isPending && retry.variables === item.id}
                  onRetry={handleRetry}
                />
              ))}
            </ul>
            <div className="border-t border-border">
              <Pagination
                page={data.page}
                size={data.size}
                totalItems={data.totalItems}
                totalPages={data.totalPages}
                itemLabel="messages"
                disabled={list.isPlaceholderData}
                onPageChange={(next) => update({ page: next > 0 ? String(next + 1) : '' })}
              />
            </div>
          </div>
        ) : null}
      </Card>
    </>
  )
}

function ProviderBanner({ provider }: { provider: ProviderStatus | undefined }) {
  if (!provider) return null
  if (!provider.enabled) {
    return (
      <div className="mb-4">
        <Alert tone="warning" title="WhatsApp is not set up">
          No messages are being queued or sent. Ask whoever runs Clinisutra for your clinic to connect WhatsApp.
        </Alert>
      </div>
    )
  }
  if (provider.simulated) {
    return (
      <div className="mb-4">
        <Alert tone="warning" title="Demo mode: messages are simulated">
          Nothing is sent to patients. Messages are marked as delivered a few seconds after "sending".
        </Alert>
      </div>
    )
  }
  if (provider.testMode) {
    return (
      <div className="mb-4">
        <Alert tone="warning" title="Test mode: patients are not being messaged">
          Every WhatsApp message is sent to the test number set on the server, not to the patient shown here.
        </Alert>
      </div>
    )
  }
  return null
}

function MessageRow({
  item,
  simulated,
  retrying,
  onRetry,
}: {
  item: NotificationItem
  simulated: boolean
  retrying: boolean
  onRetry: (item: NotificationItem) => void
}) {
  return (
    <li className="flex flex-col gap-2 px-4 py-3 sm:flex-row sm:items-start sm:justify-between sm:px-6">
      <div className="min-w-0">
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
          <Link to={`/patients/${item.patient.id}`} className="truncate font-medium hover:text-primary hover:underline">
            {item.patient.fullName}
          </Link>
          <Badge variant={STATUS_VARIANTS[item.status]}>{NOTIFICATION_STATUS_LABELS[item.status]}</Badge>
        </div>
        <p className="mt-0.5 text-sm text-muted-foreground">
          {NOTIFICATION_TYPE_LABELS[item.type]} · <span className="tabular-nums">{formatPhone(item.recipientPhone)}</span>
        </p>
        <p className="mt-0.5 text-sm text-muted-foreground">{timeline(item)}</p>
        {/* Simulated messages never reach a phone, so the patient's page is opened from here. */}
        {simulated && item.type === 'TREATMENT_CHECK' && item.params[2] && (
          <Link to={`/feeling/${item.params[2]}`} target="_blank" className="mt-0.5 inline-block text-sm text-primary hover:underline">
            Open the patient's page (demo)
          </Link>
        )}
        {item.errorMessage && (
          <p className={cn('mt-1 text-sm', item.status === 'FAILED' ? 'text-destructive' : 'text-muted-foreground')}>
            {item.status === 'FAILED' ? 'Failed: ' : item.status === 'PENDING' ? 'Last attempt failed: ' : ''}
            {item.errorMessage}
            {item.errorCode && item.status !== 'CANCELLED' && (
              <span className="ml-1 font-mono text-xs">(code {item.errorCode})</span>
            )}
          </p>
        )}
      </div>
      {item.status === 'FAILED' && (
        <Button
          variant="outline"
          size="sm"
          className="shrink-0 self-start"
          disabled={retrying}
          aria-label={`Send again: ${item.patient.fullName}`}
          onClick={() => onRetry(item)}
        >
          <RotateCw className={cn(retrying && 'animate-spin')} aria-hidden="true" />
          {retrying ? 'Queuing…' : 'Send again'}
        </Button>
      )}
    </li>
  )
}

/** The most useful time for the message's current state. */
function timeline(item: NotificationItem): string {
  const attempts = item.attempts > 1 ? ` · ${item.attempts} attempts` : ''
  switch (item.status) {
    case 'PENDING':
      return `${item.attempts > 0 ? 'Next attempt' : 'Scheduled for'} ${formatDateTime(item.scheduledAt)}${attempts}`
    case 'SENDING':
      return 'Being sent now'
    case 'SENT':
      return `Sent ${formatDateTime(item.sentAt ?? item.scheduledAt)}${attempts}`
    case 'DELIVERED':
      return `Delivered ${formatDateTime(item.deliveredAt ?? item.scheduledAt)}`
    case 'READ':
      return `Read ${formatDateTime(item.readAt ?? item.scheduledAt)}`
    case 'FAILED':
      return `Last tried ${formatDateTime(item.lastAttemptAt ?? item.scheduledAt)}${attempts}`
    case 'CANCELLED':
      return `Was due ${formatDateTime(item.scheduledAt)}`
  }
}
