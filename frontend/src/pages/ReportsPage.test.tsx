import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { addDays, formatLongDate } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { PRESETS, ReportsPage } from '@/pages/ReportsPage'
import { listDoctors } from '@/services/appointments'
import { ApiError } from '@/services/http'
import { downloadDailyCsv, getReport, type Report, type ReportParams } from '@/services/reports'
import { DOCTOR_ALPHA, DOCTOR_ALPHA_TWO } from '@/test/fixtures'
import { renderPage } from '@/test/render'

vi.mock('@/services/reports', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/reports')>()),
  getReport: vi.fn(),
  downloadDailyCsv: vi.fn(),
}))

vi.mock('@/services/appointments', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/services/appointments')>()),
  listDoctors: vi.fn(),
}))

const getReportMock = vi.mocked(getReport)
const downloadMock = vi.mocked(downloadDailyCsv)
const listDoctorsMock = vi.mocked(listDoctors)

const today = todayIsoDate()

/** The 12 months ending with the month of `to`, as the server returns them. */
function months(to: string, values: Record<string, [number, number]> = {}) {
  const [year, month] = to.split('-').map(Number)
  return Array.from({ length: 12 }, (_, index) => {
    const date = new Date(Date.UTC(year, month - 1 - (11 - index), 1))
    const key = date.toISOString().slice(0, 7)
    const [billed, collected] = values[key] ?? [0, 0]
    return { month: key, billed, collected }
  })
}

/** A report with deliberately irregular numbers, so nothing on screen can be a hard-coded value. */
function makeReport(params: ReportParams, overrides: Partial<Report> = {}): Report {
  const days: string[] = []
  for (let date = params.from; date <= params.to; date = addDays(date, 1)) days.push(date)
  return {
    from: params.from,
    to: params.to,
    doctorId: params.doctorId ?? null,
    appointments: { total: 17, completed: 11, cancelled: 3, noShow: 2 },
    newPatients: 6,
    recalls: { due: 23, reminded: 19, booked: 14, completed: 9, closedWithoutVisit: 4, conversionPercent: 39 },
    revenueVisible: true,
    revenue: { billed: 8730, collected: 6145.5, pending: 2584.5, collectedByMode: { CASH: 2145.5, UPI: 4000, CARD: 0 } },
    daily: days.map((date, index) => ({
      date,
      appointments: index + 1,
      completed: index,
      cancelled: 0,
      noShow: 0,
      billed: 1310 + index * 7,
      collected: 913 + index * 3,
    })),
    monthly: months(params.to, { [params.to.slice(0, 7)]: [41230, 38777] }),
    ...overrides,
  }
}

function serve(overrides: Partial<Report> = {}) {
  getReportMock.mockImplementation(async (params) => makeReport(params, overrides))
}

function renderReports(route = '/reports') {
  return renderPage(<ReportsPage />, { route, path: '/reports' })
}

function tile(label: string) {
  const term = screen.getAllByRole('term').find((element) => element.textContent === label)
  if (!term) throw new Error(`No tile labelled ${label}`)
  return term.parentElement as HTMLElement
}

beforeEach(() => {
  getReportMock.mockReset()
  downloadMock.mockReset()
  listDoctorsMock.mockReset()
  listDoctorsMock.mockResolvedValue([DOCTOR_ALPHA, DOCTOR_ALPHA_TWO])
})

describe('ReportsPage', () => {
  it("opens on today and shows the server's figures", async () => {
    serve()

    renderReports()

    expect(screen.getByRole('status', { name: 'Loading report' })).toBeInTheDocument()
    expect(await screen.findByText("Today's appointments")).toBeInTheDocument()
    expect(getReportMock).toHaveBeenCalledWith({ from: today, to: today, doctorId: undefined }, expect.anything())

    expect(tile("Today's appointments")).toHaveTextContent('17')
    expect(tile('Completed consultations')).toHaveTextContent('11')
    expect(tile('Cancelled')).toHaveTextContent('3')
    expect(tile('Cancelled')).toHaveTextContent('plus 2 no-show')
    expect(tile('New patients')).toHaveTextContent('6')
    expect(tile('Total billed')).toHaveTextContent('₹8,730')
    expect(tile('Amount collected')).toHaveTextContent('₹6,145.50')
    expect(tile('Amount collected')).toHaveTextContent('Cash ₹2,145.50 · UPI ₹4,000')
    expect(tile('Pending payments')).toHaveTextContent('₹2,584.50')
  })

  it('shows how the follow-ups due in the period turned out', async () => {
    serve()
    renderReports()

    expect(await screen.findByRole('heading', { name: 'Patient recall' })).toBeInTheDocument()
    expect(screen.getByText(/^23 follow-ups due in this period/)).toBeInTheDocument()
    expect(tile('Recall conversion')).toHaveTextContent('39%')
    expect(tile('Recall conversion')).toHaveTextContent('9 of 23 came back')
    expect(tile('Reminders sent')).toHaveTextContent('19')
    expect(tile('Appointments booked')).toHaveTextContent('14')
    expect(tile('Completed follow-ups')).toHaveTextContent('9')
    expect(tile('Completed follow-ups')).toHaveTextContent('plus 4 closed without a visit')
  })

  it('shows no conversion rate when no follow-ups were due', async () => {
    serve({ recalls: { due: 0, reminded: 0, booked: 0, completed: 0, closedWithoutVisit: 0, conversionPercent: null } })
    renderReports()

    expect(await screen.findByText('No follow-ups were due in this period.')).toBeInTheDocument()
    expect(tile('Recall conversion')).toHaveTextContent('–')
    expect(tile('Recall conversion')).not.toHaveTextContent('%')
  })

  it('shows whatever the server returns, not fixed numbers', async () => {
    serve({
      appointments: { total: 2, completed: 1, cancelled: 0, noShow: 0 },
      newPatients: 1,
      revenue: { billed: 123, collected: 45, pending: 78, collectedByMode: { CASH: 0, UPI: 0, CARD: 45 } },
    })

    renderReports()

    await screen.findByText("Today's appointments")
    expect(tile("Today's appointments")).toHaveTextContent('2')
    expect(tile('Total billed')).toHaveTextContent('₹123')
    expect(tile('Amount collected')).toHaveTextContent('₹45')
    expect(tile('Amount collected')).toHaveTextContent('Card ₹45')
    expect(tile('Pending payments')).toHaveTextContent('₹78')
  })

  it('draws the daily and monthly trends with a legend, and offers the same data as a table', async () => {
    serve()
    const user = userEvent.setup()

    renderReports(`/reports?from=${addDays(today, -2)}&to=${today}`)

    const daily = (await screen.findByRole('heading', { name: 'Daily revenue trend' })).closest('div.overflow-hidden') as HTMLElement
    expect(within(daily).getByRole('img', { name: /^Daily revenue from / })).toBeInTheDocument()
    expect(within(within(daily).getByRole('list', { name: 'Legend' })).getAllByRole('listitem').map((item) => item.textContent))
      .toEqual(['Collected', 'Billed'])

    await user.click(within(daily).getByRole('button', { name: 'Show table' }))

    const rows = within(within(daily).getByRole('table')).getAllByRole('row')
    expect(rows).toHaveLength(4)
    expect(rows[0]).toHaveTextContent('DateCollectedBilled')
    expect(rows[1]).toHaveTextContent(`${formatLongDate(addDays(today, -2))}₹913₹1,310`)
    expect(rows[3]).toHaveTextContent(`${formatLongDate(today)}₹919₹1,324`)

    const monthly = screen.getByRole('heading', { name: 'Monthly revenue trend' }).closest('div.overflow-hidden') as HTMLElement
    expect(within(monthly).getByRole('img', { name: /^Monthly revenue/ })).toBeInTheDocument()
    await user.click(within(monthly).getByRole('button', { name: 'Show table' }))
    const monthRows = within(within(monthly).getByRole('table')).getAllByRole('row')
    expect(monthRows).toHaveLength(13)
    expect(monthRows[12]).toHaveTextContent('₹38,777₹41,230')
  })

  it('filters by a preset period and keeps it in the URL', async () => {
    serve()
    const user = userEvent.setup()

    renderReports()
    await screen.findByText("Today's appointments")

    await user.selectOptions(screen.getByRole('combobox', { name: 'Period' }), 'last7')

    await waitFor(() =>
      expect(getReportMock).toHaveBeenLastCalledWith(
        { from: addDays(today, -6), to: today, doctorId: undefined },
        expect.anything(),
      ),
    )
    expect(screen.getByTestId('location')).toHaveTextContent(`/reports?from=${addDays(today, -6)}&to=${today}`)
    // No longer "today".
    expect(await screen.findByText('Appointments')).toBeInTheDocument()
    expect(screen.getByLabelText('From date')).toHaveValue(addDays(today, -6))
  })

  it('filters by a custom date range', async () => {
    serve()

    renderReports(`/reports?from=${addDays(today, -10)}&to=${addDays(today, -3)}`)
    await screen.findByText('Appointments')
    expect(screen.getByRole('combobox', { name: 'Period' })).toHaveValue('custom')

    fireEvent.change(screen.getByLabelText('To date'), { target: { value: addDays(today, -5) } })

    await waitFor(() =>
      expect(getReportMock).toHaveBeenLastCalledWith(
        { from: addDays(today, -10), to: addDays(today, -5), doctorId: undefined },
        expect.anything(),
      ),
    )
  })

  it('filters by doctor and says new patients are for the whole clinic', async () => {
    serve()
    const user = userEvent.setup()

    renderReports()
    await screen.findByRole('option', { name: 'Dr. Test Alpha Two' })

    await user.selectOptions(screen.getByRole('combobox', { name: 'Doctor' }), DOCTOR_ALPHA_TWO.id)

    await waitFor(() =>
      expect(getReportMock).toHaveBeenLastCalledWith(
        { from: today, to: today, doctorId: DOCTOR_ALPHA_TWO.id },
        expect.anything(),
      ),
    )
    expect(screen.getByTestId('location')).toHaveTextContent(`/reports?doctorId=${DOCTOR_ALPHA_TWO.id}`)
    await waitFor(() => expect(tile('New patients')).toHaveTextContent('whole clinic'))
  })

  it('refuses a backwards or overlong range without asking the server for it', async () => {
    serve()

    renderReports(`/reports?from=${today}&to=${addDays(today, -3)}`)

    expect(await screen.findByText('The end date is before the start date.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Export CSV' })).toBeDisabled()
    expect(getReportMock.mock.calls.every(([params]) => params.from <= params.to)).toBe(true)
  })

  it('hides revenue from staff who may not see it', async () => {
    serve({ revenueVisible: false, revenue: null, monthly: null })

    renderReports()

    await screen.findByText("Today's appointments")
    expect(tile("Today's appointments")).toHaveTextContent('17')
    expect(screen.getByText('Revenue is shown to the clinic owner only')).toBeInTheDocument()
    expect(screen.queryByText('Total billed')).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Daily revenue trend' })).not.toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })

  it('shows empty states when nothing was recorded', async () => {
    getReportMock.mockImplementation(async (params) =>
      makeReport(params, {
        appointments: { total: 0, completed: 0, cancelled: 0, noShow: 0 },
        newPatients: 0,
        recalls: { due: 0, reminded: 0, booked: 0, completed: 0, closedWithoutVisit: 0, conversionPercent: null },
        revenue: { billed: 0, collected: 0, pending: 0, collectedByMode: { CASH: 0, UPI: 0, CARD: 0 } },
        daily: [{ date: params.from, appointments: 0, completed: 0, cancelled: 0, noShow: 0, billed: 0, collected: 0 }],
        monthly: months(params.to),
      }),
    )

    renderReports()

    expect(await screen.findByText('Nothing recorded in this period')).toBeInTheDocument()
    expect(tile("Today's appointments")).toHaveTextContent('0')
    expect(tile('Amount collected')).toHaveTextContent('₹0')
    expect(screen.getByText('No bills or payments in this period.')).toBeInTheDocument()
    expect(screen.getByText('No bills or payments in the last 12 months.')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Show table' })).not.toBeInTheDocument()
  })

  it('exports the current filters as CSV', async () => {
    serve()
    downloadMock.mockResolvedValue()
    const user = userEvent.setup()

    renderReports(`/reports?from=${addDays(today, -6)}&to=${today}&doctorId=${DOCTOR_ALPHA.id}`)
    await screen.findByText('Appointments')

    await user.click(screen.getByRole('button', { name: 'Export CSV' }))

    await waitFor(() =>
      expect(downloadMock).toHaveBeenCalledWith({ from: addDays(today, -6), to: today, doctorId: DOCTOR_ALPHA.id }),
    )
    await waitFor(() => expect(screen.getByRole('button', { name: 'Export CSV' })).toBeEnabled())
  })

  it('says so when the export fails', async () => {
    serve()
    downloadMock.mockRejectedValue(new ApiError(0, 'Cannot reach the server. Check your connection and try again.'))
    const user = userEvent.setup()

    renderReports()
    await screen.findByText("Today's appointments")
    await user.click(screen.getByRole('button', { name: 'Export CSV' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The report could not be exported')
    expect(alert).toHaveTextContent('Cannot reach the server')
  })

  it('shows an error state that can retry', async () => {
    getReportMock.mockRejectedValueOnce(new ApiError(500, 'Something went wrong. Please try again.'))
    const user = userEvent.setup()

    renderReports()

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('The report could not be loaded')

    serve()
    await user.click(within(alert).getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText("Today's appointments")).toBeInTheDocument()
  })
})

describe('report period presets', () => {
  const on = (key: string, day: string) => PRESETS.find((preset) => preset.key === key)?.range(day)

  it('computes each range from the given day', () => {
    expect(on('today', '2027-03-15')).toEqual(['2027-03-15', '2027-03-15'])
    expect(on('yesterday', '2027-03-01')).toEqual(['2027-02-28', '2027-02-28'])
    expect(on('last7', '2027-03-15')).toEqual(['2027-03-09', '2027-03-15'])
    expect(on('last30', '2027-03-15')).toEqual(['2027-02-14', '2027-03-15'])
    expect(on('thisMonth', '2027-03-15')).toEqual(['2027-03-01', '2027-03-15'])
    expect(on('lastMonth', '2027-03-15')).toEqual(['2027-02-01', '2027-02-28'])
    expect(on('lastMonth', '2028-03-31')).toEqual(['2028-02-01', '2028-02-29'])
    expect(on('lastMonth', '2027-01-10')).toEqual(['2026-12-01', '2026-12-31'])
  })
})
