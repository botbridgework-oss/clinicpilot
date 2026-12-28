import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { BillingDialog } from '@/components/appointments/BillingDialog'
import { labelIndices, niceTicks, separate } from '@/components/charts/chartUtils'
import { formatRupees, formatRupeesAxis, parseAmount } from '@/lib/money'
import { addPayment, getBilling, setBill, voidPayment, type Billing } from '@/services/billing'
import { ApiError } from '@/services/http'
import { makeAppointment } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/billing', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/billing')>()),
  addPayment: vi.fn(),
  getBilling: vi.fn(),
  setBill: vi.fn(),
  voidPayment: vi.fn(),
}))

const getBillingMock = vi.mocked(getBilling)
const setBillMock = vi.mocked(setBill)
const addPaymentMock = vi.mocked(addPayment)
const voidPaymentMock = vi.mocked(voidPayment)

const appointment = makeAppointment({ status: 'COMPLETED' })

function billing(overrides: Partial<Billing> = {}): Billing {
  return {
    appointmentId: appointment.id,
    billedAmount: null,
    paidAmount: 0,
    pendingAmount: 0,
    payments: [],
    ...overrides,
  }
}

const cashPayment = {
  id: 'payment-1',
  amount: 300,
  mode: 'CASH' as const,
  referenceNo: null,
  paidAt: '2027-03-15T04:45:00Z',
  voided: false,
  voidedAt: null,
  voidReason: null,
}

/** Makes a change succeed and, as the real server would, makes the next read return the new bill. */
function succeedWith(mock: { mockImplementation: (fn: () => Promise<Billing>) => unknown }, next: Billing) {
  mock.mockImplementation(async () => {
    getBillingMock.mockResolvedValue(next)
    return next
  })
}

const onClose = vi.fn()

function renderDialog() {
  return renderPage(<BillingDialog appointment={appointment} onClose={onClose} />)
}

function figure(label: string) {
  const term = screen.getAllByRole('term').find((element) => element.textContent === label)
  return term?.parentElement as HTMLElement
}

beforeEach(() => {
  getBillingMock.mockReset()
  setBillMock.mockReset()
  addPaymentMock.mockReset()
  voidPaymentMock.mockReset()
  onClose.mockReset()
})

describe('BillingDialog', () => {
  it('asks for the bill first: no payment can be taken before a visit is billed', async () => {
    getBillingMock.mockResolvedValue(billing())
    succeedWith(setBillMock, billing({ billedAmount: 500, pendingAmount: 500 }))
    const user = userEvent.setup()

    renderDialog()

    expect(screen.getByRole('status', { name: 'Loading bill' })).toBeInTheDocument()
    const amount = await screen.findByLabelText('Bill amount (₹)')
    expect(figure('Billed')).toHaveTextContent('—')
    expect(screen.queryByRole('button', { name: 'Record payment' })).not.toBeInTheDocument()

    await user.type(amount, '500')
    await user.click(screen.getByRole('button', { name: 'Save bill' }))

    await waitFor(() => expect(setBillMock).toHaveBeenCalledWith(appointment.id, 500))
    expect(await screen.findByRole('button', { name: 'Record payment' })).toBeInTheDocument()
    expect(figure('Billed')).toHaveTextContent('₹500')
    expect(figure('Due')).toHaveTextContent('₹500')
  })

  it('offers the amount still due and records the payment', async () => {
    getBillingMock.mockResolvedValue(billing({ billedAmount: 800, paidAmount: 300, pendingAmount: 500, payments: [cashPayment] }))
    succeedWith(
      addPaymentMock,
      billing({
        billedAmount: 800,
        paidAmount: 800,
        pendingAmount: 0,
        payments: [cashPayment, { ...cashPayment, id: 'payment-2', amount: 500, mode: 'UPI', referenceNo: 'SYNTH-REF-1' }],
      }),
    )
    const user = userEvent.setup()

    renderDialog()

    expect(await screen.findByLabelText('Amount received (₹)')).toHaveValue('500')
    expect(figure('Received')).toHaveTextContent('₹300')

    await user.selectOptions(screen.getByLabelText('Paid by'), 'UPI')
    await user.type(screen.getByLabelText(/^Reference/), 'SYNTH-REF-1')
    await user.click(screen.getByRole('button', { name: 'Record payment' }))

    await waitFor(() =>
      expect(addPaymentMock).toHaveBeenCalledWith(appointment.id, { amount: 500, mode: 'UPI', referenceNo: 'SYNTH-REF-1' }),
    )
    expect(await screen.findByText('This visit is paid in full.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Record payment' })).not.toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: 'Payments' })).getAllByRole('listitem')).toHaveLength(2)
  })

  it('refuses invalid amounts and overpayment before sending anything', async () => {
    getBillingMock.mockResolvedValue(billing({ billedAmount: 500, pendingAmount: 500 }))
    const user = userEvent.setup()

    renderDialog()
    const amount = await screen.findByLabelText('Amount received (₹)')

    await user.clear(amount)
    await user.type(amount, '600')
    await user.click(screen.getByRole('button', { name: 'Record payment' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Only ₹500 is still due for this visit.')

    await user.clear(amount)
    await user.type(amount, 'abc')
    await user.click(screen.getByRole('button', { name: 'Record payment' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Enter the amount received')

    const bill = screen.getByLabelText('Bill amount (₹)')
    await user.clear(bill)
    await user.type(bill, '-5')
    await user.click(screen.getByRole('button', { name: 'Update bill' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Enter the bill amount in rupees')

    expect(addPaymentMock).not.toHaveBeenCalled()
    expect(setBillMock).not.toHaveBeenCalled()
  })

  it("shows the server's refusal, for example lowering a bill below what was received", async () => {
    getBillingMock.mockResolvedValue(billing({ billedAmount: 500, paidAmount: 300, pendingAmount: 200, payments: [cashPayment] }))
    setBillMock.mockRejectedValue(
      new ApiError(409, '₹300.00 has already been received for this visit. Void a payment first if the bill should be lower.', { code: 'BELOW_PAID' }),
    )
    const user = userEvent.setup()

    renderDialog()
    const bill = await screen.findByLabelText('Bill amount (₹)')
    await user.clear(bill)
    await user.type(bill, '100')
    await user.click(screen.getByRole('button', { name: 'Update bill' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('₹300.00 has already been received for this visit.')
  })

  it('voids a payment only with a reason', async () => {
    getBillingMock.mockResolvedValue(billing({ billedAmount: 500, paidAmount: 300, pendingAmount: 200, payments: [cashPayment] }))
    succeedWith(
      voidPaymentMock,
      billing({
        billedAmount: 500,
        paidAmount: 0,
        pendingAmount: 500,
        payments: [{ ...cashPayment, voided: true, voidedAt: '2027-03-15T04:50:00Z', voidReason: 'Wrong amount' }],
      }),
    )
    const user = userEvent.setup()

    renderDialog()
    await user.click(await screen.findByRole('button', { name: 'Void payment of ₹300' }))

    await user.click(screen.getByRole('button', { name: 'Void payment' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Say why this payment is being voided.')
    expect(voidPaymentMock).not.toHaveBeenCalled()

    await user.type(screen.getByLabelText('Reason for voiding'), 'Wrong amount')
    await user.click(screen.getByRole('button', { name: 'Void payment' }))

    await waitFor(() => expect(voidPaymentMock).toHaveBeenCalledWith('payment-1', 'Wrong amount'))
    expect(await screen.findByText('Voided')).toBeInTheDocument()
    expect(figure('Received')).toHaveTextContent('₹0')
    expect(figure('Due')).toHaveTextContent('₹500')
    expect(screen.queryByRole('button', { name: /^Void payment of/ })).not.toBeInTheDocument()
  })

  it('closes on Escape and on the close button', async () => {
    getBillingMock.mockResolvedValue(billing())
    const user = userEvent.setup()

    renderDialog()
    await screen.findByLabelText('Bill amount (₹)')

    await user.keyboard('{Escape}')
    await user.click(screen.getByRole('button', { name: 'Close billing' }))

    expect(onClose).toHaveBeenCalledTimes(2)
  })

  it('reports a bill that could not be loaded', async () => {
    getBillingMock.mockRejectedValue(new ApiError(404, 'Appointment not found'))

    renderDialog()

    expect(await screen.findByRole('alert')).toHaveTextContent('The bill could not be loaded')
  })
})

describe('money formatting', () => {
  it('uses Indian digit grouping and shows paise only when there are any', () => {
    expect(formatRupees(0)).toBe('₹0')
    expect(formatRupees(1700)).toBe('₹1,700')
    expect(formatRupees(123456.5)).toBe('₹1,23,456.50')
    expect(formatRupeesAxis(1500, false)).toBe('₹1,500')
    expect(formatRupeesAxis(150000, true)).toBe('₹1.5L')
  })

  it('parses typed amounts and rejects anything else', () => {
    expect(parseAmount('500')).toBe(500)
    expect(parseAmount(' 1,250.50 ')).toBe(1250.5)
    expect(parseAmount('0')).toBe(0)
    for (const bad of ['', 'abc', '-5', '10.005', '12345678', '5.']) {
      expect(parseAmount(bad)).toBeNull()
    }
  })
})

describe('chart helpers', () => {
  it('chooses round axis values that reach the maximum', () => {
    expect(niceTicks(1324)).toEqual([0, 500, 1000, 1500])
    expect(niceTicks(41230)).toEqual([0, 20000, 40000, 60000])
    expect(niceTicks(4)).toEqual([0, 1, 2, 3, 4])
    expect(niceTicks(0)).toEqual([0, 1])
    for (const max of [1, 7, 93, 250, 999, 8730, 123456]) {
      const ticks = niceTicks(max)
      expect(ticks[0]).toBe(0)
      expect(ticks[ticks.length - 1]).toBeGreaterThanOrEqual(max)
      expect(ticks.length).toBeLessThanOrEqual(7)
    }
  })

  it('thins x labels but always keeps the first and last', () => {
    expect(labelIndices(5, 8)).toEqual([0, 1, 2, 3, 4])
    const thinned = labelIndices(31, 6)
    expect(thinned[0]).toBe(0)
    expect(thinned[thinned.length - 1]).toBe(30)
    expect(thinned.length).toBeLessThanOrEqual(6)
  })

  it('moves close end labels apart and keeps them inside the plot', () => {
    expect(separate(100, 160, 16, 0, 200)).toEqual([100, 160])
    expect(separate(100, 104, 16, 0, 200)).toEqual([94, 110])
    expect(separate(104, 100, 16, 0, 200)).toEqual([110, 94])
    expect(separate(2, 3, 16, 0, 200)).toEqual([0, 16])
    expect(separate(199, 198, 16, 0, 200)).toEqual([200, 184])
  })
})
