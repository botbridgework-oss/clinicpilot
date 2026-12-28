import { request, requestFile } from '@/services/http'

export type PaymentMode = 'CASH' | 'UPI' | 'CARD'

export interface ReportDay {
  /** ISO date */
  date: string
  appointments: number
  completed: number
  cancelled: number
  noShow: number
  /** Null when the signed-in user may not see revenue. */
  billed: number | null
  collected: number | null
}

export interface ReportMonth {
  /** yyyy-MM */
  month: string
  billed: number
  collected: number
}

/**
 * Everything on the reports dashboard, computed by the server from the
 * clinic's own records.
 *
 * - billed: bills of visits in the range, by appointment date
 * - collected: payments actually received in the range, by payment date
 * - pending: what is still owed on the billed visits in the range
 */
export interface Report {
  from: string
  to: string
  doctorId: string | null
  appointments: { total: number; completed: number; cancelled: number; noShow: number }
  /** Registered in the range, clinic-wide: a doctor filter does not narrow it. */
  newPatients: number
  /** Follow-ups whose date is in the range, and what became of them so far. */
  recalls: {
    due: number
    /** A WhatsApp reminder was sent. */
    reminded: number
    /** The patient made a later appointment that was not cancelled. */
    booked: number
    /** The patient came back for a completed visit. */
    completed: number
    /** Staff marked it completed and the patient has not been back. */
    closedWithoutVisit: number
    /** Completed out of due; null when none were due. */
    conversionPercent: number | null
  }
  /** False for staff who may not see revenue; then `revenue` and `monthly` are null. */
  revenueVisible: boolean
  revenue: {
    billed: number
    collected: number
    pending: number
    collectedByMode: Record<PaymentMode, number>
  } | null
  daily: ReportDay[]
  /** The 12 months ending with the month of `to`, oldest first. */
  monthly: ReportMonth[] | null
}

export interface ReportParams {
  from: string
  to: string
  doctorId?: string
}

function query(params: ReportParams): string {
  const search = new URLSearchParams({ from: params.from, to: params.to })
  if (params.doctorId) search.set('doctorId', params.doctorId)
  return search.toString()
}

export function getReport(params: ReportParams, signal?: AbortSignal): Promise<Report> {
  return request<Report>(`/api/v1/reports/summary?${query(params)}`, { signal })
}

/** Fetches the daily rows as CSV and hands the file to the browser to save. */
export async function downloadDailyCsv(params: ReportParams): Promise<void> {
  const file = await requestFile(`/api/v1/reports/daily.csv?${query(params)}`, 'text/csv')
  const url = URL.createObjectURL(new Blob([file.text], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = file.filename ?? `clinicpilot-daily-report-${params.from}-to-${params.to}.csv`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
