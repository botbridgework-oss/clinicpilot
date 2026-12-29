import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'

import { TONES, type Tone } from '@/lib/tones'
import { cn } from '@/lib/utils'

interface StatTileProps {
  label: string
  value: ReactNode
  icon: LucideIcon
  tone: Tone
  note?: ReactNode
  /** A white card; only the icon carries the colour. */
  plain?: boolean
  /** Makes the whole tile a link. */
  to?: string
}

/** One number with its name. Goes inside a <dl>. */
export function StatTile({ label, value, icon: Icon, tone, note, plain, to }: StatTileProps) {
  const className = cn('flex items-start justify-between gap-3 rounded-xl border p-4', plain ? 'border-border bg-card shadow-sm' : TONES[tone].card)
  const body = (
    <>
      <div className="min-w-0">
        <dt className="text-sm font-medium text-foreground/75">{label}</dt>
        <dd className="mt-1 text-2xl font-bold tabular-nums tracking-tight sm:text-3xl">{value}</dd>
        {note && <dd className="mt-1 text-xs text-foreground/70">{note}</dd>}
      </div>
      <span aria-hidden="true" className={cn('hidden size-10 shrink-0 items-center justify-center rounded-lg sm:flex', TONES[tone].solid)}>
        <Icon className="size-5" />
      </span>
    </>
  )
  return to ? (
    <Link to={to} className={cn(className, 'transition-shadow hover:shadow-md')}>
      {body}
    </Link>
  ) : (
    <div className={className}>{body}</div>
  )
}
