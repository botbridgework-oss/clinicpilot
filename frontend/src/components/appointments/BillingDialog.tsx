import { useId, useState, type FormEvent } from 'react'

import { Alert } from '@/components/StateViews'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useAddPayment, useBilling, useSetBill, useVoidPayment } from '@/hooks/useBilling'
import { formatDateTime } from '@/lib/format'
import { formatRupees, parseAmount } from '@/lib/money'
import type { Appointment } from '@/services/appointments'
import { PAYMENT_MODE_LABELS, PAYMENT_MODES, type Billing, type PaymentRecord } from '@/services/billing'
import { errorMessage } from '@/services/http'
import type { PaymentMode } from '@/services/reports'

interface BillingDialogProps {
  appointment: Appointment
  onClose: () => void
}

/**
 * The bill for one visit: what was charged, what has been received, and what
 * is still due. A wrong payment is voided with a reason, never edited.
 */
export function BillingDialog({ appointment, onClose }: BillingDialogProps) {
  const billing = useBilling(appointment.id)

  return (
    <Dialog
      title="Billing"
      description={`${appointment.patient.fullName} · ${appointment.doctor.fullName}`}
      size="md"
      onClose={onClose}
    >
      <div className="space-y-5">
        {billing.isPending ? (
          <div role="status" aria-label="Loading bill" className="space-y-3">
            <Skeleton className="h-16" />
            <Skeleton className="h-24" />
          </div>
        ) : billing.isError ? (
          <Alert title="The bill could not be loaded">
            {errorMessage(billing.error)}{' '}
            <button type="button" className="font-medium underline" onClick={() => void billing.refetch()}>
              Try again
            </button>
          </Alert>
        ) : (
          <BillingBody key={`${billing.data.billedAmount}-${billing.data.payments.length}`} billing={billing.data} />
        )}
      </div>
    </Dialog>
  )
}

function BillingBody({ billing }: { billing: Billing }) {
  const appointmentId = billing.appointmentId
  const setBill = useSetBill(appointmentId)
  const addPayment = useAddPayment(appointmentId)
  const billed = billing.billedAmount !== null

  const [billText, setBillText] = useState(billing.billedAmount === null ? '' : String(billing.billedAmount))
  const [payText, setPayText] = useState(billing.pendingAmount > 0 ? String(billing.pendingAmount) : '')
  const [mode, setMode] = useState<PaymentMode>('CASH')
  const [reference, setReference] = useState('')
  const [problem, setProblem] = useState<string | null>(null)

  function saveBill(event: FormEvent) {
    event.preventDefault()
    const amount = parseAmount(billText)
    if (amount === null) return setProblem('Enter the bill amount in rupees, for example 500 or 499.50.')
    setProblem(null)
    setBill.mutate(amount, { onError: (error) => setProblem(errorMessage(error)) })
  }

  function takePayment(event: FormEvent) {
    event.preventDefault()
    const amount = parseAmount(payText)
    if (amount === null || amount <= 0) return setProblem('Enter the amount received, for example 500.')
    if (amount > billing.pendingAmount) {
      return setProblem(`Only ${formatRupees(billing.pendingAmount)} is still due for this visit.`)
    }
    setProblem(null)
    addPayment.mutate(
      { amount, mode, referenceNo: reference.trim() || null },
      { onError: (error) => setProblem(errorMessage(error)) },
    )
  }

  return (
    <>
      {problem && <Alert title={problem} />}

      <dl className="grid grid-cols-3 gap-2 text-center">
        <Figure label="Billed" value={billed ? formatRupees(billing.billedAmount as number) : '—'} />
        <Figure label="Received" value={formatRupees(billing.paidAmount)} />
        <Figure label="Due" value={formatRupees(billing.pendingAmount)} emphasis={billing.pendingAmount > 0} />
      </dl>

      <form onSubmit={saveBill} noValidate className="flex items-end gap-2">
        <div className="min-w-0 flex-1">
          <label htmlFor="bill-amount" className="mb-1.5 block text-sm font-medium">
            Bill amount (₹)
          </label>
          <Input
            id="bill-amount"
            inputMode="decimal"
            autoComplete="off"
            value={billText}
            onChange={(event) => setBillText(event.target.value)}
          />
        </div>
        <Button type="submit" variant="outline" disabled={setBill.isPending}>
          {setBill.isPending ? 'Saving…' : billed ? 'Update bill' : 'Save bill'}
        </Button>
      </form>

      {billed && billing.pendingAmount > 0 && (
        <form onSubmit={takePayment} noValidate className="space-y-3 rounded-lg border border-border p-3">
          <h3 className="text-sm font-semibold">Record a payment</h3>
          <div className="grid gap-3 sm:grid-cols-2">
            <div>
              <label htmlFor="pay-amount" className="mb-1.5 block text-sm font-medium">
                Amount received (₹)
              </label>
              <Input
                id="pay-amount"
                inputMode="decimal"
                autoComplete="off"
                value={payText}
                onChange={(event) => setPayText(event.target.value)}
              />
            </div>
            <div>
              <label htmlFor="pay-mode" className="mb-1.5 block text-sm font-medium">
                Paid by
              </label>
              <Select id="pay-mode" value={mode} onChange={(event) => setMode(event.target.value as PaymentMode)}>
                {PAYMENT_MODES.map((value) => (
                  <option key={value} value={value}>
                    {PAYMENT_MODE_LABELS[value]}
                  </option>
                ))}
              </Select>
            </div>
          </div>
          {mode !== 'CASH' && (
            <div>
              <label htmlFor="pay-reference" className="mb-1.5 block text-sm font-medium">
                Reference <span className="font-normal text-muted-foreground">(optional)</span>
              </label>
              <Input
                id="pay-reference"
                maxLength={100}
                autoComplete="off"
                value={reference}
                onChange={(event) => setReference(event.target.value)}
              />
            </div>
          )}
          <Button type="submit" className="w-full" disabled={addPayment.isPending}>
            {addPayment.isPending ? 'Saving…' : 'Record payment'}
          </Button>
        </form>
      )}

      {billed && billing.pendingAmount === 0 && billing.payments.some((payment) => !payment.voided) && (
        <p className="rounded-md bg-success-soft px-3 py-2 text-sm text-success">This visit is paid in full.</p>
      )}

      {billing.payments.length > 0 && (
        <section aria-label="Payments">
          <h3 className="mb-2 text-sm font-semibold">Payments</h3>
          <ul className="divide-y divide-border rounded-lg border border-border">
            {billing.payments.map((payment) => (
              <PaymentRow key={payment.id} payment={payment} appointmentId={appointmentId} />
            ))}
          </ul>
        </section>
      )}
    </>
  )
}

function Figure({ label, value, emphasis }: { label: string; value: string; emphasis?: boolean }) {
  return (
    <div className="rounded-lg bg-muted px-2 py-2">
      <dt className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{label}</dt>
      <dd className={`mt-0.5 text-lg font-semibold tabular-nums ${emphasis ? 'text-warning' : ''}`}>{value}</dd>
    </div>
  )
}

function PaymentRow({ payment, appointmentId }: { payment: PaymentRecord; appointmentId: string }) {
  const voidPayment = useVoidPayment(appointmentId)
  const [voiding, setVoiding] = useState(false)
  const [reason, setReason] = useState('')
  const [problem, setProblem] = useState<string | null>(null)
  const reasonId = useId()

  function confirmVoid(event: FormEvent) {
    event.preventDefault()
    if (!reason.trim()) return setProblem('Say why this payment is being voided.')
    setProblem(null)
    voidPayment.mutate(
      { paymentId: payment.id, reason: reason.trim() },
      { onError: (error) => setProblem(errorMessage(error)) },
    )
  }

  return (
    <li className="px-3 py-2">
      <div className="flex items-center justify-between gap-3">
        <div className="min-w-0">
          <p className="flex flex-wrap items-center gap-x-2">
            <span className={`font-medium tabular-nums ${payment.voided ? 'text-muted-foreground line-through' : ''}`}>
              {formatRupees(payment.amount)}
            </span>
            <span className="text-sm text-muted-foreground">{PAYMENT_MODE_LABELS[payment.mode]}</span>
            {payment.voided && <Badge variant="danger">Voided</Badge>}
          </p>
          <p className="text-xs text-muted-foreground">
            {formatDateTime(payment.paidAt)}
            {payment.referenceNo && ` · Ref ${payment.referenceNo}`}
            {payment.voided && payment.voidReason && ` · ${payment.voidReason}`}
          </p>
        </div>
        {!payment.voided && !voiding && (
          <Button
            variant="ghost"
            size="sm"
            aria-label={`Void payment of ${formatRupees(payment.amount)}`}
            onClick={() => setVoiding(true)}
          >
            Void
          </Button>
        )}
      </div>
      {voiding && !payment.voided && (
        <form onSubmit={confirmVoid} noValidate className="mt-2 space-y-2">
          <label htmlFor={reasonId} className="block text-sm font-medium">
            Reason for voiding
          </label>
          <Input id={reasonId} maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} />
          {problem && (
            <p role="alert" className="text-sm text-destructive">
              {problem}
            </p>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="outline" size="sm" onClick={() => setVoiding(false)} disabled={voidPayment.isPending}>
              Keep payment
            </Button>
            <Button type="submit" variant="destructive" size="sm" disabled={voidPayment.isPending}>
              {voidPayment.isPending ? 'Voiding…' : 'Void payment'}
            </Button>
          </div>
        </form>
      )}
    </li>
  )
}
