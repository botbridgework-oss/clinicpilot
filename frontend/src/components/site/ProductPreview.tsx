import { useState, type ReactNode } from 'react'

import { cn } from '@/lib/utils'

// Invented examples. Tokens only: no people, real or made up.
const QUEUE = [
  { token: 6, time: '10:00', status: 'Completed' },
  { token: 7, time: '10:15', status: 'With doctor' },
  { token: 8, time: '10:30', status: 'Waiting' },
  { token: 9, time: '10:45', status: 'Waiting' },
  { token: 10, time: '11:00', status: 'Waiting' },
]
const MEDICINES = ['Paracetamol 500 mg', 'Paracetamol 650 mg', 'Pantoprazole 40 mg']
const FOLLOW_UPS = [
  { token: 3, due: 'Was due 2 days ago', status: 'Overdue' },
  { token: 5, due: 'Due today', status: 'Due today' },
  { token: 6, due: 'Due in 4 days', status: 'Upcoming' },
  { token: 2, due: 'Due in 1 week', status: 'Upcoming' },
]

const TABS: { label: string; caption: string; screen: ReactNode }[] = [
  { label: 'Live queue', caption: 'Reception and doctor see the same list', screen: <QueueScreen /> },
  { label: 'Prescription', caption: 'Medicine names appear as the doctor types', screen: <PrescriptionScreen /> },
  { label: 'Follow-ups', caption: 'See who is due back, and who is late', screen: <FollowUpScreen /> },
]

/** A picture of the product with three views to switch between. */
export function ProductPreview() {
  const [chosen, setChosen] = useState(0)
  const { caption, screen } = TABS[chosen]
  return (
    <section aria-label="A look inside Clinisutra" className="flex min-w-0 flex-col">
      <div className="flex-1 overflow-hidden rounded-2xl border border-border bg-card shadow-xl">
        <div className="flex items-center justify-between gap-4 border-b border-border px-5 py-3">
          <p className="font-semibold">{caption}</p>
          <p className="shrink-0 text-sm text-muted-foreground">Sample data</p>
        </div>
        <div className="min-h-76 p-3 sm:p-5">{screen}</div>
      </div>
      <div className="mt-3 grid grid-cols-3 gap-2 sm:gap-3">
        {TABS.map(({ label }, index) => (
          <button
            key={label}
            type="button"
            aria-pressed={index === chosen}
            onClick={() => setChosen(index)}
            className={cn(
              'flex min-h-12 items-center gap-3 rounded-xl border bg-card px-3 py-2 text-left text-sm font-semibold transition-colors sm:px-4',
              index === chosen ? 'border-primary text-primary-hover' : 'border-border hover:border-primary',
            )}
          >
            <span
              aria-hidden="true"
              className={cn(
                'hidden size-6 shrink-0 items-center justify-center rounded-md text-xs sm:flex',
                index === chosen ? 'bg-primary text-white' : 'bg-primary-soft text-primary-hover',
              )}
            >
              {index + 1}
            </span>
            {label}
          </button>
        ))}
      </div>
    </section>
  )
}

function Row({ token, detail, status, current }: { token: number; detail: string; status: string; current: boolean }) {
  return (
    <li
      className={cn(
        'flex items-center gap-4 rounded-lg px-3 py-3.5 text-sm tabular-nums',
        current && 'bg-primary-soft font-medium text-primary-hover',
      )}
    >
      <span className="w-18 shrink-0 font-medium">Token {token}</span>
      <span className="flex-1">{detail}</span>
      <span className={cn(!current && 'text-muted-foreground')}>{status}</span>
    </li>
  )
}

function QueueScreen() {
  return (
    <ul>
      {QUEUE.map(({ token, time, status }) => (
        <Row key={token} token={token} detail={time} status={status} current={status === 'With doctor'} />
      ))}
    </ul>
  )
}

function PrescriptionScreen() {
  return (
    <div className="px-3 py-2 text-sm">
      <p className="font-medium">Medicine</p>
      <p className="mt-1.5 rounded-md border border-primary px-3 py-2.5">
        pa<span className="ml-px border-l-2 border-primary" />
      </p>
      <ul className="mt-1 rounded-md border border-border p-1 shadow-md">
        {MEDICINES.map((name, index) => (
          <li key={name} className={cn('rounded px-3 py-2.5', index === 0 && 'bg-primary-soft text-primary-hover')}>
            <strong>{name.slice(0, 2)}</strong>
            {name.slice(2)}
          </li>
        ))}
      </ul>
    </div>
  )
}

function FollowUpScreen() {
  return (
    <ul>
      {FOLLOW_UPS.map(({ token, due, status }) => (
        <Row key={token} token={token} detail={due} status={status} current={status === 'Due today'} />
      ))}
    </ul>
  )
}
