import {
  CalendarCheck2,
  CalendarDays,
  CircleCheck,
  CircleX,
  Download,
  IndianRupee,
  Loader2,
  MessageSquare,
  ReceiptText,
  TrendingUp,
  UserPlus,
  Wallet,
} from 'lucide-react'
import { useState } from 'react'
import { useSearchParams } from 'react-router'

import { DoctorFilter } from '@/components/appointments/DoctorFilter'
import { ChartCard } from '@/components/charts/ChartCard'
import type { ChartSeries } from '@/components/charts/chartUtils'
import { GroupedBarChart } from '@/components/charts/GroupedBarChart'
import { LineChart } from '@/components/charts/LineChart'
import { PageHeader } from '@/components/PageHeader'
import { StatTile } from '@/components/StatTile'
import { Alert, ErrorState } from '@/components/StateViews'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input, Select } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useDoctors } from '@/hooks/useAppointments'
import { useReport } from '@/hooks/useBilling'
import { addDays, formatLongDate, isIsoDate } from '@/lib/datetime'
import { todayIsoDate } from '@/lib/format'
import { formatRupees, formatRupeesAxis } from '@/lib/money'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/services/http'
import { downloadDailyCsv, type Report } from '@/services/reports'

const MAX_RANGE_DAYS = 366

const SHORT_DAY = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', timeZone: 'UTC' })
const SHORT_MONTH = new Intl.DateTimeFormat('en-IN', { month: 'short', timeZone: 'UTC' })
const LONG_MONTH = new Intl.DateTimeFormat('en-IN', { month: 'long', year: 'numeric', timeZone: 'UTC' })

function utcDate(iso: string): Date {
  const [year, month, day] = iso.split('-').map(Number)
  return new Date(Date.UTC(year, month - 1, day ?? 1))
}

/** The named ranges offered above the report. Each returns [from, to] for a given today. */
export const PRESETS: { key: string; label: string; range: (today: string) => [string, string] }[] = [
  { key: 'today', label: 'Today', range: (today) => [today, today] },
  { key: 'yesterday', label: 'Yesterday', range: (today) => [addDays(today, -1), addDays(today, -1)] },
  { key: 'last7', label: 'Last 7 days', range: (today) => [addDays(today, -6), today] },
  { key: 'last30', label: 'Last 30 days', range: (today) => [addDays(today, -29), today] },
  { key: 'thisMonth', label: 'This month', range: (today) => [`${today.slice(0, 7)}-01`, today] },
  {
    key: 'lastMonth',
    label: 'Last month',
    range: (today) => {
      const lastDay = addDays(`${today.slice(0, 7)}-01`, -1)
      return [`${lastDay.slice(0, 7)}-01`, lastDay]
    },
  },
]

/**
 * Reports and analytics for a date range, optionally for one doctor. Every
 * number comes from the server's calculation over the clinic's records;
 * nothing here is computed from, or filled in with, sample values.
 */
export function ReportsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const today = todayIsoDate()
  const fromParam = searchParams.get('from')
  const toParam = searchParams.get('to')
  const from = isIsoDate(fromParam) ? fromParam : today
  const to = isIsoDate(toParam) ? toParam : from
  const doctorId = searchParams.get('doctorId') ?? ''

  const rangeProblem =
    to < from
      ? 'The end date is before the start date.'
      : addDays(from, MAX_RANGE_DAYS - 1) < to
        ? `Choose a range of at most ${MAX_RANGE_DAYS} days.`
        : null

  function update(changes: { from?: string; to?: string; doctorId?: string }) {
    const next = { from, to, doctorId, ...changes }
    const params: Record<string, string> = {}
    if (next.from !== today || next.to !== today) {
      params.from = next.from
      params.to = next.to
    }
    if (next.doctorId) params.doctorId = next.doctorId
    setSearchParams(params)
  }

  const preset = PRESETS.find((candidate) => {
    const [presetFrom, presetTo] = candidate.range(today)
    return presetFrom === from && presetTo === to
  })

  const doctors = useDoctors()
  const params = { from, to, doctorId: doctorId || undefined }
  // Not requested at all while the range is invalid.
  const report = useReport(rangeProblem ? { from: today, to: today, doctorId: params.doctorId } : params)

  const [exporting, setExporting] = useState(false)
  const [exportProblem, setExportProblem] = useState<string | null>(null)

  async function exportCsv() {
    setExporting(true)
    setExportProblem(null)
    try {
      await downloadDailyCsv(params)
    } catch (error) {
      setExportProblem(errorMessage(error))
    } finally {
      setExporting(false)
    }
  }

  const isToday = from === today && to === today
  const rangeLabel = from === to ? formatLongDate(from) : `${formatLongDate(from)} to ${formatLongDate(to)}`

  return (
    <>
      <PageHeader
        title="Reports"
        description={rangeLabel}
        actions={
          <Button variant="outline" onClick={() => void exportCsv()} disabled={exporting || Boolean(rangeProblem)}>
            {exporting ? <Loader2 className="animate-spin" aria-hidden="true" /> : <Download aria-hidden="true" />}
            {exporting ? 'Preparing…' : 'Export CSV'}
          </Button>
        }
      />

      {/* Filters: one row above everything they apply to. */}
      <div className="mb-4 grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
        <Select
          aria-label="Period"
          value={preset?.key ?? 'custom'}
          onChange={(event) => {
            const chosen = PRESETS.find((candidate) => candidate.key === event.target.value)
            if (chosen) {
              const [nextFrom, nextTo] = chosen.range(today)
              update({ from: nextFrom, to: nextTo })
            }
          }}
        >
          {PRESETS.map((candidate) => (
            <option key={candidate.key} value={candidate.key}>
              {candidate.label}
            </option>
          ))}
          <option value="custom" disabled={Boolean(preset)}>
            Custom range
          </option>
        </Select>
        <Input
          type="date"
          aria-label="From date"
          value={from}
          max={today}
          onChange={(event) => {
            if (isIsoDate(event.target.value)) update({ from: event.target.value })
          }}
        />
        <Input
          type="date"
          aria-label="To date"
          value={to}
          onChange={(event) => {
            if (isIsoDate(event.target.value)) update({ to: event.target.value })
          }}
        />
        <DoctorFilter doctors={doctors.data} value={doctorId} onChange={(value) => update({ doctorId: value })} />
      </div>

      {exportProblem && (
        <div className="mb-4">
          <Alert title="The report could not be exported">{exportProblem}</Alert>
        </div>
      )}

      {rangeProblem ? (
        <Alert tone="warning" title="Choose a different date range">
          {rangeProblem}
        </Alert>
      ) : report.isPending ? (
        <div role="status" aria-label="Loading report" className="space-y-4">
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            {Array.from({ length: 4 }, (_, index) => (
              <Skeleton key={index} className="h-24" />
            ))}
          </div>
          <Skeleton className="h-72" />
        </div>
      ) : report.isError ? (
        <Card>
          <ErrorState
            title="The report could not be loaded"
            message={errorMessage(report.error)}
            onRetry={() => void report.refetch()}
          />
        </Card>
      ) : (
        <div
          aria-busy={report.isPlaceholderData}
          className={cn('space-y-4 transition-opacity', report.isPlaceholderData && 'opacity-60')}
        >
          <ReportBody report={report.data} isToday={isToday} hasDoctorFilter={doctorId !== ''} />
        </div>
      )}
    </>
  )
}

function ReportBody({ report, isToday, hasDoctorFilter }: { report: Report; isToday: boolean; hasDoctorFilter: boolean }) {
  const { appointments, revenue } = report
  const nothingHappened =
    appointments.total === 0 &&
    report.newPatients === 0 &&
    report.recalls.due === 0 &&
    (!revenue || revenue.collected === 0)

  return (
    <>
      {nothingHappened && (
        <Alert tone="warning" title="Nothing recorded in this period">
          No appointments, new patients, follow-ups or payments were found for the dates{hasDoctorFilter ? ' and doctor' : ''} you
          chose.
        </Alert>
      )}

      <dl className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatTile icon={CalendarDays} tone="blue" label={isToday ? "Today's appointments" : 'Appointments'} value={String(appointments.total)} />
        <StatTile icon={CircleCheck} tone="green" label="Completed consultations" value={String(appointments.completed)} />
        <StatTile icon={CircleX} tone="rose"
          label="Cancelled"
          value={String(appointments.cancelled)}
          note={appointments.noShow > 0 ? `plus ${appointments.noShow} no-show` : undefined}
        />
        <StatTile icon={UserPlus} tone="violet"
          label="New patients"
          value={String(report.newPatients)}
          note={hasDoctorFilter ? 'whole clinic' : undefined}
        />
      </dl>

      <RecallFigures recalls={report.recalls} />

      {revenue ? (
        <dl className="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <StatTile icon={ReceiptText} tone="orange" label="Total billed" value={formatRupees(revenue.billed)} note="Bills of visits in this period" />
          <StatTile icon={IndianRupee} tone="teal"
            label="Amount collected"
            value={formatRupees(revenue.collected)}
            note={collectedNote(revenue.collectedByMode)}
          />
          <StatTile icon={Wallet} tone="rose"
            label="Pending payments"
            value={formatRupees(revenue.pending)}
            note="Still owed on those visits"
          />
        </dl>
      ) : (
        <Alert tone="warning" title="Revenue is shown to the clinic owner only">
          Billed, collected and pending amounts, and the revenue trends, are not part of your view.
        </Alert>
      )}

      {revenue && report.monthly && <RevenueCharts report={report} />}
    </>
  )
}

function RecallFigures({ recalls }: { recalls: Report['recalls'] }) {
  const { due, conversionPercent } = recalls
  return (
    <section aria-labelledby="recall-figures" className="space-y-2">
      <div>
        <h2 id="recall-figures" className="text-lg font-semibold tracking-tight">
          Patient recall
        </h2>
        <p className="text-xs text-muted-foreground">
          {due === 0
            ? 'No follow-ups were due in this period.'
            : `${due} follow-up${due === 1 ? '' : 's'} due in this period, and what has happened with ${due === 1 ? 'it' : 'them'} so far.`}
        </p>
      </div>
      <dl className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatTile icon={TrendingUp} tone="fuchsia"
          label="Recall conversion"
          value={conversionPercent === null ? '–' : `${conversionPercent}%`}
          note={due > 0 ? `${recalls.completed} of ${due} came back` : undefined}
        />
        <StatTile icon={MessageSquare} tone="green" label="Reminders sent" value={String(recalls.reminded)} note="Follow-ups reminded on WhatsApp" />
        <StatTile icon={CalendarCheck2} tone="blue" label="Appointments booked" value={String(recalls.booked)} note="Follow-ups with a later appointment" />
        <StatTile icon={CircleCheck} tone="teal"
          label="Completed follow-ups"
          value={String(recalls.completed)}
          note={
            recalls.closedWithoutVisit > 0
              ? `plus ${recalls.closedWithoutVisit} closed without a visit`
              : 'Patient came back for a visit'
          }
        />
      </dl>
    </section>
  )
}

function collectedNote(byMode: Record<string, number>): string {
  const parts = [
    ['Cash', byMode.CASH],
    ['UPI', byMode.UPI],
    ['Card', byMode.CARD],
  ]
    .filter(([, amount]) => (amount as number) > 0)
    .map(([label, amount]) => `${label} ${formatRupees(amount as number)}`)
  return parts.length > 0 ? parts.join(' · ') : 'Payments received in this period'
}

function RevenueCharts({ report }: { report: Report }) {
  const daily = report.daily
  const monthly = report.monthly ?? []

  // Collected first: it is the real money, and keeps the same colour in both charts.
  const dailySeries: ChartSeries[] = [
    { key: 'collected', label: 'Collected', color: 'var(--color-series-1)', values: daily.map((day) => day.collected ?? 0) },
    { key: 'billed', label: 'Billed', color: 'var(--color-series-2)', values: daily.map((day) => day.billed ?? 0) },
  ]
  const monthlySeries: ChartSeries[] = [
    { key: 'collected', label: 'Collected', color: 'var(--color-series-1)', values: monthly.map((month) => month.collected) },
    { key: 'billed', label: 'Billed', color: 'var(--color-series-2)', values: monthly.map((month) => month.billed) },
  ]

  const dayLabels = daily.map((day) => SHORT_DAY.format(utcDate(day.date)))
  const dayLongLabels = daily.map((day) => formatLongDate(day.date))
  const monthLabels = monthly.map((month) => SHORT_MONTH.format(utcDate(`${month.month}-01`)))
  const monthLongLabels = monthly.map((month) => LONG_MONTH.format(utcDate(`${month.month}-01`)))

  return (
    <>
      <ChartCard
        title="Daily revenue trend"
        description="Collected is counted on the day a payment was taken; billed on the day of the visit."
        rowHeading="Date"
        rowLabels={dayLongLabels}
        series={dailySeries}
        formatValue={formatRupees}
        emptyMessage="No bills or payments in this period."
      >
        <LineChart
          labels={dayLabels}
          tooltipLabels={dayLongLabels}
          series={dailySeries}
          formatValue={formatRupees}
          formatAxis={formatRupeesAxis}
          ariaLabel={`Daily revenue from ${dayLongLabels[0]} to ${dayLongLabels[dayLongLabels.length - 1]}: collected and billed amounts. Use Show table for the figures.`}
        />
      </ChartCard>

      <ChartCard
        title="Monthly revenue trend"
        description={`The 12 months to ${monthLongLabels[monthLongLabels.length - 1] ?? ''}, whatever period is chosen above.`}
        rowHeading="Month"
        rowLabels={monthLongLabels}
        series={monthlySeries}
        formatValue={formatRupees}
        emptyMessage="No bills or payments in the last 12 months."
      >
        <GroupedBarChart
          labels={monthLabels}
          tooltipLabels={monthLongLabels}
          series={monthlySeries}
          formatValue={formatRupees}
          formatAxis={formatRupeesAxis}
          ariaLabel="Monthly revenue for the last 12 months: collected and billed amounts. Use Show table for the figures."
        />
      </ChartCard>
    </>
  )
}
