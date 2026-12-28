import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useId, useState, type ReactNode } from 'react'

import { Alert } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import { Input, Select, Textarea } from '@/components/ui/input'
import { addDays } from '@/lib/datetime'
import { formatDate, formatDateTime, todayIsoDate } from '@/lib/format'
import { errorMessage } from '@/services/http'
import {
  completeRecall,
  CONTACT_CHANNELS,
  CONTACT_OUTCOMES,
  listContacts,
  MAX_SNOOZE_DAYS,
  outcomeLabel,
  recordContact,
  reopenRecall,
  snoozeRecall,
  type ContactChannel,
  type ContactOutcome,
  type RecallRow,
} from '@/services/recalls'

export type RecallAction = 'contact' | 'snooze' | 'complete' | 'reopen'

interface DialogProps {
  row: RecallRow
  recallId: string
  onClose: () => void
}

/** The dialog for one action on one recall. */
export function RecallActionDialog({ action, ...props }: DialogProps & { action: RecallAction }) {
  switch (action) {
    case 'contact':
      return <ContactDialog {...props} />
    case 'snooze':
      return <SnoozeDialog {...props} />
    case 'complete':
      return <CompleteRecallDialog {...props} />
    case 'reopen':
      return <ReopenDialog {...props} />
  }
}

/** Runs an action, refreshes the recall page and closes the dialog. */
function useRecallAction<T>(action: (input: T) => Promise<unknown>, onClose: () => void) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: action,
    onSuccess: onClose,
    // Refresh on failure too: a conflict means the recall changed since the page was loaded.
    onSettled: () => queryClient.invalidateQueries({ queryKey: ['recalls'] }),
  })
}

function ActionDialog({
  title,
  row,
  confirm,
  pending,
  error,
  onConfirm,
  onClose,
  children,
}: {
  title: string
  row: RecallRow
  confirm: string
  pending: boolean
  error: unknown
  onConfirm: () => void
  onClose: () => void
  children: ReactNode
}) {
  return (
    <Dialog
      title={title}
      description={
        <>
          {row.patientName}
          {row.followUpDate && <> · follow-up {formatDate(row.followUpDate)}</>}
        </>
      }
      onClose={onClose}
      dismissable={!pending}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={pending}>
            Cancel
          </Button>
          <Button onClick={onConfirm} disabled={pending}>
            {pending ? 'Saving…' : confirm}
          </Button>
        </>
      }
    >
      <div className="grid gap-4">
        {children}
        {error != null && <Alert title="This was not saved">{errorMessage(error)}</Alert>}
      </div>
    </Dialog>
  )
}

function NoteField({ value, onChange, disabled }: { value: string; onChange: (v: string) => void; disabled: boolean }) {
  const id = useId()
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium">
        Note <span className="font-normal text-muted-foreground">(optional)</span>
      </label>
      <Textarea
        id={id}
        rows={2}
        maxLength={500}
        disabled={disabled}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      />
    </div>
  )
}

function ContactDialog({ row, recallId, onClose }: DialogProps) {
  const channelId = useId()
  const outcomeId = useId()
  const [channel, setChannel] = useState<ContactChannel>('PHONE')
  const [outcome, setOutcome] = useState<ContactOutcome | ''>('')
  const [note, setNote] = useState('')
  const [problem, setProblem] = useState<string | null>(null)
  const history = useQuery({
    queryKey: ['recalls', 'contacts', recallId],
    queryFn: ({ signal }) => listContacts(recallId, signal),
    staleTime: 0,
  })
  const mutation = useRecallAction(
    (chosen: ContactOutcome) => recordContact(recallId, { channel, outcome: chosen, note: note.trim() || null }),
    onClose,
  )

  return (
    <ActionDialog
      title="Record contact"
      row={row}
      confirm="Save contact"
      pending={mutation.isPending}
      error={mutation.error}
      onClose={onClose}
      onConfirm={() => {
        if (!outcome) return setProblem('Choose what came of it.')
        mutation.mutate(outcome)
      }}
    >
      <div>
        <label htmlFor={channelId} className="mb-1.5 block text-sm font-medium">
          Contacted by
        </label>
        <Select
          id={channelId}
          disabled={mutation.isPending}
          value={channel}
          onChange={(event) => setChannel(event.target.value as ContactChannel)}
        >
          {CONTACT_CHANNELS.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </Select>
      </div>
      <div>
        <label htmlFor={outcomeId} className="mb-1.5 block text-sm font-medium">
          Outcome
        </label>
        <Select
          id={outcomeId}
          disabled={mutation.isPending}
          aria-invalid={problem !== null}
          value={outcome}
          onChange={(event) => {
            setOutcome(event.target.value as ContactOutcome | '')
            setProblem(null)
          }}
        >
          <option value="">Choose…</option>
          {CONTACT_OUTCOMES.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </Select>
        {problem && (
          <p role="alert" className="mt-1.5 text-sm text-destructive">
            {problem}
          </p>
        )}
      </div>
      <NoteField value={note} onChange={setNote} disabled={mutation.isPending} />

      <section aria-label="Contact history" className="border-t border-border pt-3">
        <h3 className="text-sm font-medium">Contact history</h3>
        {history.isPending && <p className="mt-1 text-sm text-muted-foreground">Loading…</p>}
        {history.isError && <p className="mt-1 text-sm text-destructive">{errorMessage(history.error)}</p>}
        {history.data?.length === 0 && <p className="mt-1 text-sm text-muted-foreground">No contact recorded yet.</p>}
        <ul className="mt-2 max-h-40 space-y-2 overflow-y-auto text-sm">
          {history.data?.map((entry) => (
            <li key={entry.id}>
              <span className="font-medium">{outcomeLabel(entry.outcome)}</span>{' '}
              <span className="text-muted-foreground">
                · {CONTACT_CHANNELS.find((option) => option.value === entry.channel)?.label} ·{' '}
                {formatDateTime(entry.contactedAt)} · {entry.contactedBy}
              </span>
              {entry.note && <p className="whitespace-pre-wrap text-muted-foreground">{entry.note}</p>}
            </li>
          ))}
        </ul>
      </section>
    </ActionDialog>
  )
}

const SNOOZE_PRESETS = [
  { label: '3 days', days: 3 },
  { label: '1 week', days: 7 },
  { label: '1 month', days: 30 },
]

function SnoozeDialog({ row, recallId, onClose }: DialogProps) {
  const dateId = useId()
  const today = todayIsoDate()
  const [until, setUntil] = useState(addDays(today, 7))
  const [problem, setProblem] = useState<string | null>(null)
  const mutation = useRecallAction((date: string) => snoozeRecall(recallId, date), onClose)

  return (
    <ActionDialog
      title="Snooze recall"
      row={row}
      confirm="Snooze"
      pending={mutation.isPending}
      error={mutation.error}
      onClose={onClose}
      onConfirm={() => {
        if (!until) return setProblem('Choose a date.')
        mutation.mutate(until)
      }}
    >
      <div>
        <label htmlFor={dateId} className="mb-1.5 block text-sm font-medium">
          Snooze until
        </label>
        <Input
          id={dateId}
          type="date"
          min={addDays(today, 1)}
          max={addDays(today, MAX_SNOOZE_DAYS)}
          disabled={mutation.isPending}
          value={until}
          onChange={(event) => {
            setUntil(event.target.value)
            setProblem(null)
          }}
        />
        {problem && (
          <p role="alert" className="mt-1.5 text-sm text-destructive">
            {problem}
          </p>
        )}
        <div className="mt-2 flex flex-wrap gap-2">
          {SNOOZE_PRESETS.map((preset) => (
            <Button
              key={preset.days}
              size="sm"
              variant="outline"
              disabled={mutation.isPending}
              onClick={() => setUntil(addDays(today, preset.days))}
            >
              {preset.label}
            </Button>
          ))}
        </div>
        <p className="mt-2 text-sm text-muted-foreground">
          The recall comes back on this date. The follow-up date does not change, and no WhatsApp reminder goes out while
          it is snoozed.
        </p>
      </div>
    </ActionDialog>
  )
}

function CompleteRecallDialog({ row, recallId, onClose }: DialogProps) {
  const [note, setNote] = useState('')
  const mutation = useRecallAction((text: string) => completeRecall(recallId, text.trim() || null), onClose)
  return (
    <ActionDialog
      title="Mark recall completed?"
      row={row}
      confirm="Mark completed"
      pending={mutation.isPending}
      error={mutation.error}
      onClose={onClose}
      onConfirm={() => mutation.mutate(note)}
    >
      <p className="text-sm text-muted-foreground">
        Use this when no visit is needed any more. A recall completes by itself when the patient comes back. Appointments
        are not affected.
      </p>
      <NoteField value={note} onChange={setNote} disabled={mutation.isPending} />
    </ActionDialog>
  )
}

function ReopenDialog({ row, recallId, onClose }: DialogProps) {
  const mutation = useRecallAction(() => reopenRecall(recallId), onClose)
  return (
    <ActionDialog
      title="Reopen recall?"
      row={row}
      confirm="Reopen"
      pending={mutation.isPending}
      error={mutation.error}
      onClose={onClose}
      onConfirm={() => mutation.mutate(undefined)}
    >
      <p className="text-sm text-muted-foreground">
        The recall returns to the list and follows its follow-up date again.
      </p>
    </ActionDialog>
  )
}
