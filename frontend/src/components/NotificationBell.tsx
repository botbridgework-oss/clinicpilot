import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, Bell, Clock, FlaskConical, type LucideIcon } from 'lucide-react'
import { Link } from 'react-router'

import { useAppointments } from '@/hooks/useAppointments'
import { useAuth } from '@/hooks/useAuth'
import { useProviderStatus } from '@/hooks/useNotifications'
import { usePopover } from '@/hooks/usePopover'
import { todayIsoDate } from '@/lib/format'
import { listNotifications } from '@/services/notifications'

interface Notice {
  key: string
  icon: LucideIcon
  tone: 'danger' | 'info'
  title: string
  detail: string
  to: string
  /** Counts towards the number on the bell. */
  count: number
}

const REFRESH_MS = 60_000

/**
 * What needs attention right now, from live data:
 * patients waiting to be seen, WhatsApp messages that failed, and whether
 * WhatsApp is not set up or only simulated. Nothing here is a stored
 * "notification"; each line is a current count that links to its page.
 */
export function useNotices(): Notice[] {
  const { user } = useAuth()
  const today = todayIsoDate()
  // A doctor is told about their own waiting patients; the front desk about everyone's.
  const doctorId = user?.role === 'DOCTOR' ? user.id : undefined
  const waiting = useAppointments(
    { from: today, to: today, doctorId, statuses: ['CHECKED_IN'] },
    { refetchIntervalMs: REFRESH_MS },
  )
  const failed = useQuery({
    queryKey: ['notifications', 'failed-count'],
    queryFn: ({ signal }) => listNotifications({ status: 'FAILED', page: 0, size: 1 }, signal),
    refetchInterval: REFRESH_MS,
  })
  const provider = useProviderStatus()

  const notices: Notice[] = []
  const waitingCount = waiting.data?.length ?? 0
  if (waitingCount > 0) {
    notices.push({
      key: 'waiting',
      icon: Clock,
      tone: 'info',
      title: `${waitingCount} ${waitingCount === 1 ? 'patient is' : 'patients are'} waiting`,
      detail: doctorId ? 'Checked in for you and not yet seen.' : 'Checked in and not yet seen.',
      to: '/queue',
      count: waitingCount,
    })
  }
  const failedCount = failed.data?.totalItems ?? 0
  if (failedCount > 0) {
    notices.push({
      key: 'failed',
      icon: AlertTriangle,
      tone: 'danger',
      title: `${failedCount} WhatsApp ${failedCount === 1 ? 'message' : 'messages'} failed`,
      detail: 'See why, and send again.',
      to: '/messages?status=FAILED',
      count: failedCount,
    })
  }
  if (provider.data && !provider.data.enabled) {
    notices.push({
      key: 'whatsapp-off',
      icon: AlertTriangle,
      tone: 'info',
      title: 'WhatsApp is not set up',
      detail: 'No confirmations or reminders are being sent.',
      to: '/messages',
      count: 0,
    })
  } else if (provider.data?.simulated) {
    notices.push({
      key: 'whatsapp-demo',
      icon: FlaskConical,
      tone: 'info',
      title: 'WhatsApp is simulated',
      detail: 'Demo mode: nothing is sent to patients.',
      to: '/messages',
      count: 0,
    })
  }
  return notices
}

export function NotificationBell() {
  const notices = useNotices()
  const { open, toggle, close, containerRef } = usePopover<HTMLDivElement>()
  const count = notices.reduce((sum, notice) => sum + notice.count, 0)
  const label = count === 0 ? 'Notifications' : `Notifications, ${count} needing attention`

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        aria-label={label}
        aria-expanded={open}
        aria-haspopup="true"
        onClick={toggle}
        className="relative flex size-10 items-center justify-center rounded-md text-foreground hover:bg-muted"
      >
        <Bell className="size-5" aria-hidden="true" />
        {count > 0 && (
          <span
            aria-hidden="true"
            className="absolute right-1 top-1 flex min-w-4.5 items-center justify-center rounded-full bg-destructive px-1 text-[10px] font-semibold leading-4 text-primary-foreground"
          >
            {count > 99 ? '99+' : count}
          </span>
        )}
      </button>

      {open && (
        <div
          role="region"
          aria-label="Notifications"
          className="absolute right-0 top-full z-30 mt-1 w-80 max-w-[calc(100vw-1.5rem)] overflow-hidden rounded-md border border-border bg-card shadow-lg"
        >
          <p className="border-b border-border px-4 py-2.5 text-sm font-semibold">Needs attention</p>
          {notices.length === 0 ? (
            <p className="px-4 py-6 text-center text-sm text-muted-foreground">Nothing needs attention right now.</p>
          ) : (
            <ul className="divide-y divide-border">
              {notices.map((notice) => (
                <li key={notice.key}>
                  <Link to={notice.to} onClick={close} className="flex items-start gap-3 px-4 py-3 hover:bg-muted/60">
                    <notice.icon
                      className={`mt-0.5 size-4 shrink-0 ${notice.tone === 'danger' ? 'text-destructive' : 'text-muted-foreground'}`}
                      aria-hidden="true"
                    />
                    <span className="min-w-0">
                      <span className="block text-sm font-medium">{notice.title}</span>
                      <span className="block text-sm text-muted-foreground">{notice.detail}</span>
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  )
}
