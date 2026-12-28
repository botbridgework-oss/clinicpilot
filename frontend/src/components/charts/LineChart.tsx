import { useState } from 'react'

import {
  labelIndices,
  niceTicks,
  separate,
  useElementWidth,
  type ChartSeries,
} from '@/components/charts/chartUtils'

interface LineChartProps {
  /** One label per point along the x axis, e.g. "15 Mar". */
  labels: string[]
  /** A fuller label for the tooltip, e.g. "Monday, 15 March 2027". */
  tooltipLabels?: string[]
  series: ChartSeries[]
  formatValue: (value: number) => string
  formatAxis: (value: number, compact: boolean) => string
  /** Describes the chart to screen readers; the table view carries the numbers. */
  ariaLabel: string
}

const HEIGHT = 260
const MARGIN = { top: 16, right: 16, bottom: 28, left: 56 }
const END_LABEL_WIDTH = 86
const MARKER_LIMIT = 31

/**
 * A line per series over time, with a crosshair and tooltip on hover.
 * Lines are 2px; points are marked while there are few enough to read, and
 * each line is named at its end as well as in the legend.
 */
export function LineChart({ labels, tooltipLabels, series, formatValue, formatAxis, ariaLabel }: LineChartProps) {
  const [containerRef, width] = useElementWidth<HTMLDivElement>(640)
  const [hovered, setHovered] = useState<number | null>(null)

  const count = labels.length
  const showEndLabels = width >= 520 && count > 1
  const right = MARGIN.right + (showEndLabels ? END_LABEL_WIDTH : 0)
  const plotWidth = Math.max(width - MARGIN.left - right, 40)
  const plotHeight = HEIGHT - MARGIN.top - MARGIN.bottom

  const max = Math.max(0, ...series.flatMap((s) => s.values))
  const ticks = niceTicks(max)
  const top = ticks[ticks.length - 1]
  const compact = top >= 10_000

  const x = (index: number) => MARGIN.left + (count === 1 ? plotWidth / 2 : (index / (count - 1)) * plotWidth)
  const y = (value: number) => MARGIN.top + plotHeight - (value / top) * plotHeight

  function indexAt(clientX: number, bounds: DOMRect): number {
    if (count === 1) return 0
    const ratio = (clientX - bounds.left - MARGIN.left) / plotWidth
    return Math.min(count - 1, Math.max(0, Math.round(ratio * (count - 1))))
  }

  // Name each line at its end; nudge the names apart if the lines finish close together.
  const endYs = series.map((s) => y(s.values[count - 1] ?? 0))
  const labelYs =
    series.length === 2
      ? separate(endYs[0], endYs[1], 16, MARGIN.top + 6, MARGIN.top + plotHeight)
      : endYs

  const tooltipLeft = hovered === null ? 0 : x(hovered)
  const tooltipOnLeft = tooltipLeft > MARGIN.left + plotWidth / 2

  return (
    <div ref={containerRef} className="relative">
      <svg
        width={width}
        height={HEIGHT}
        role="img"
        aria-label={ariaLabel}
        className="block select-none"
        onPointerMove={(event) => setHovered(indexAt(event.clientX, event.currentTarget.getBoundingClientRect()))}
        onPointerLeave={() => setHovered(null)}
      >
        {ticks.map((tick) => (
          <g key={tick}>
            <line
              x1={MARGIN.left}
              x2={MARGIN.left + plotWidth}
              y1={y(tick)}
              y2={y(tick)}
              stroke="var(--color-chart-grid)"
              strokeWidth={1}
            />
            <text x={MARGIN.left - 8} y={y(tick)} dy="0.32em" textAnchor="end" className="fill-muted-foreground text-[11px]">
              {formatAxis(tick, compact)}
            </text>
          </g>
        ))}

        {labelIndices(count, Math.max(2, Math.floor(plotWidth / 72))).map((index) => (
          <text
            key={index}
            x={x(index)}
            y={HEIGHT - 8}
            textAnchor={count === 1 ? 'middle' : index === 0 ? 'start' : index === count - 1 ? 'end' : 'middle'}
            className="fill-muted-foreground text-[11px]"
          >
            {labels[index]}
          </text>
        ))}

        {hovered !== null && (
          <line
            x1={x(hovered)}
            x2={x(hovered)}
            y1={MARGIN.top}
            y2={MARGIN.top + plotHeight}
            stroke="var(--color-muted-foreground)"
            strokeWidth={1}
          />
        )}

        {series.map((s) => (
          <g key={s.key}>
            {count > 1 && (
              <polyline
                points={s.values.map((value, index) => `${x(index)},${y(value)}`).join(' ')}
                fill="none"
                stroke={s.color}
                strokeWidth={2}
                strokeLinejoin="round"
                strokeLinecap="round"
              />
            )}
            {s.values.map((value, index) =>
              count <= MARKER_LIMIT || index === hovered ? (
                <circle
                  key={index}
                  cx={x(index)}
                  cy={y(value)}
                  r={index === hovered ? 5 : 4}
                  fill={s.color}
                  stroke="var(--color-card)"
                  strokeWidth={2}
                />
              ) : null,
            )}
          </g>
        ))}

        {showEndLabels &&
          series.map((s, index) => (
            <text
              key={s.key}
              x={MARGIN.left + plotWidth + 10}
              y={labelYs[index]}
              dy="0.32em"
              className="fill-foreground text-[11px] font-medium"
            >
              {s.label}
            </text>
          ))}
      </svg>

      {hovered !== null && (
        <div
          role="status"
          className="pointer-events-none absolute top-2 z-10 min-w-36 rounded-md border border-border bg-card px-3 py-2 text-xs shadow-md"
          style={tooltipOnLeft ? { right: width - tooltipLeft + 12 } : { left: tooltipLeft + 12 }}
        >
          <p className="mb-1 font-medium">{(tooltipLabels ?? labels)[hovered]}</p>
          {series.map((s) => (
            <p key={s.key} className="flex items-center justify-between gap-4">
              <span className="flex items-center gap-1.5 text-muted-foreground">
                <span className="size-2 rounded-full" style={{ background: s.color }} aria-hidden="true" />
                {s.label}
              </span>
              <span className="font-medium tabular-nums">{formatValue(s.values[hovered])}</span>
            </p>
          ))}
        </div>
      )}
    </div>
  )
}
