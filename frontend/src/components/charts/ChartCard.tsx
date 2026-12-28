import { BarChart3, Table2 } from 'lucide-react'
import { useState, type ReactNode } from 'react'

import type { ChartSeries } from '@/components/charts/chartUtils'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Table, TableBody, TableCell, TableHead, TableHeaderCell, TableRow } from '@/components/ui/table'

interface ChartCardProps {
  title: string
  /** What the chart measures, in a sentence. */
  description: string
  /** Heading of the first table column, e.g. "Date" or "Month". */
  rowHeading: string
  /** One name per row, for the table view. */
  rowLabels: string[]
  series: ChartSeries[]
  formatValue: (value: number) => string
  /** Shown instead of the chart when every value is zero. */
  emptyMessage: string
  children: ReactNode
}

/**
 * The frame around a chart: title, legend, and a switch to the same numbers
 * as a table. The table is how the data reaches screen readers, and anyone
 * who cannot tell the series colours apart.
 */
export function ChartCard({
  title,
  description,
  rowHeading,
  rowLabels,
  series,
  formatValue,
  emptyMessage,
  children,
}: ChartCardProps) {
  const [asTable, setAsTable] = useState(false)
  const isEmpty = series.every((s) => s.values.every((value) => value === 0))

  return (
    <Card className="overflow-hidden">
      <div className="flex flex-wrap items-start justify-between gap-3 border-b border-border px-4 py-3 sm:px-6">
        <div className="min-w-0">
          <h2 className="text-base font-semibold">{title}</h2>
          <p className="mt-0.5 text-sm text-muted-foreground">{description}</p>
        </div>
        {!isEmpty && (
          <Button variant="outline" size="sm" aria-pressed={asTable} onClick={() => setAsTable((current) => !current)}>
            {asTable ? <BarChart3 aria-hidden="true" /> : <Table2 aria-hidden="true" />}
            {asTable ? 'Show chart' : 'Show table'}
          </Button>
        )}
      </div>

      {isEmpty ? (
        <p className="px-4 py-10 text-center text-sm text-muted-foreground sm:px-6">{emptyMessage}</p>
      ) : asTable ? (
        <div className="max-h-80 overflow-y-auto">
          <Table>
            <caption className="sr-only">{title}</caption>
            <TableHead className="sticky top-0 bg-muted">
              <TableRow>
                <TableHeaderCell>{rowHeading}</TableHeaderCell>
                {series.map((s) => (
                  <TableHeaderCell key={s.key} className="text-right">
                    {s.label}
                  </TableHeaderCell>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {rowLabels.map((label, index) => (
                <TableRow key={index}>
                  <TableHeaderCell scope="row" className="whitespace-nowrap font-normal">
                    {label}
                  </TableHeaderCell>
                  {series.map((s) => (
                    <TableCell key={s.key} className="text-right tabular-nums">
                      {formatValue(s.values[index])}
                    </TableCell>
                  ))}
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      ) : (
        <div className="px-2 pb-2 pt-3 sm:px-4">
          {series.length > 1 && (
            <ul className="mb-1 flex flex-wrap gap-x-4 gap-y-1 px-2 text-xs text-muted-foreground" aria-label="Legend">
              {series.map((s) => (
                <li key={s.key} className="flex items-center gap-1.5">
                  <span className="size-2.5 rounded-sm" style={{ background: s.color }} aria-hidden="true" />
                  {s.label}
                </li>
              ))}
            </ul>
          )}
          {children}
        </div>
      )}
    </Card>
  )
}
