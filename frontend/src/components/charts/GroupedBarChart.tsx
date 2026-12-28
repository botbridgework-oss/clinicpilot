import { useState } from 'react'

import { niceTicks, useElementWidth, type ChartSeries } from '@/components/charts/chartUtils'

interface GroupedBarChartProps {
  /** One label per group along the x axis, e.g. "Mar". */
  labels: string[]
  /** A fuller label for the tooltip, e.g. "March 2027". */
  tooltipLabels?: string[]
  series: ChartSeries[]
  formatValue: (value: number) => string
  formatAxis: (value: number, compact: boolean) => string
  ariaLabel: string
}

const HEIGHT = 260
const MARGIN = { top: 16, right: 16, bottom: 28, left: 56 }
const MAX_BAR = 24
const GAP = 2
const RADIUS = 4

/** A bar with a rounded top and a square foot on the baseline. */
function barPath(x: number, y: number, width: number, height: number): string {
  const r = Math.min(RADIUS, width / 2, height)
  return [
    `M${x},${y + height}`,
    `V${y + r}`,
    `Q${x},${y} ${x + r},${y}`,
    `H${x + width - r}`,
    `Q${x + width},${y} ${x + width},${y + r}`,
    `V${y + height}`,
    'Z',
  ].join(' ')
}

/**
 * Side-by-side bars for each group (month), with a tooltip for the hovered
 * group. Bars are capped at 24px and separated by a 2px gap.
 */
export function GroupedBarChart({
  labels,
  tooltipLabels,
  series,
  formatValue,
  formatAxis,
  ariaLabel,
}: GroupedBarChartProps) {
  const [containerRef, width] = useElementWidth<HTMLDivElement>(640)
  const [hovered, setHovered] = useState<number | null>(null)

  const count = labels.length
  const plotWidth = Math.max(width - MARGIN.left - MARGIN.right, 40)
  const plotHeight = HEIGHT - MARGIN.top - MARGIN.bottom
  const band = plotWidth / count
  const barWidth = Math.max(2, Math.min(MAX_BAR, (band * 0.7 - GAP * (series.length - 1)) / series.length))
  const groupWidth = barWidth * series.length + GAP * (series.length - 1)

  const max = Math.max(0, ...series.flatMap((s) => s.values))
  const ticks = niceTicks(max)
  const top = ticks[ticks.length - 1]
  const compact = top >= 10_000
  const baseline = MARGIN.top + plotHeight
  const y = (value: number) => baseline - (value / top) * plotHeight

  // Thin the x labels on narrow screens rather than letting them collide.
  const labelEvery = Math.ceil(36 / band)
  const tooltipCentre = hovered === null ? 0 : MARGIN.left + band * hovered + band / 2
  const tooltipOnLeft = tooltipCentre > MARGIN.left + plotWidth / 2

  return (
    <div ref={containerRef} className="relative">
      <svg
        width={width}
        height={HEIGHT}
        role="img"
        aria-label={ariaLabel}
        className="block select-none"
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

        {labels.map((label, index) => {
          const groupLeft = MARGIN.left + band * index + (band - groupWidth) / 2
          return (
            <g key={index}>
              {hovered === index && (
                <rect x={MARGIN.left + band * index} y={MARGIN.top} width={band} height={plotHeight} fill="var(--color-muted)" />
              )}
              {series.map((s, seriesIndex) => {
                const value = s.values[index]
                const height = (value / top) * plotHeight
                if (height <= 0) return null
                return (
                  <path
                    key={s.key}
                    d={barPath(groupLeft + seriesIndex * (barWidth + GAP), baseline - height, barWidth, height)}
                    fill={s.color}
                  />
                )
              })}
              {(index % labelEvery === 0 || index === count - 1) && (
                <text
                  x={MARGIN.left + band * index + band / 2}
                  y={HEIGHT - 8}
                  textAnchor="middle"
                  className="fill-muted-foreground text-[11px]"
                >
                  {label}
                </text>
              )}
              {/* The whole column is the hover target, not just the bars. */}
              <rect
                x={MARGIN.left + band * index}
                y={MARGIN.top}
                width={band}
                height={plotHeight}
                fill="transparent"
                onPointerEnter={() => setHovered(index)}
                onPointerMove={() => setHovered(index)}
              />
            </g>
          )
        })}

        <line x1={MARGIN.left} x2={MARGIN.left + plotWidth} y1={baseline} y2={baseline} stroke="var(--color-input)" strokeWidth={1} />
      </svg>

      {hovered !== null && (
        <div
          role="status"
          className="pointer-events-none absolute top-2 z-10 min-w-36 rounded-md border border-border bg-card px-3 py-2 text-xs shadow-md"
          style={tooltipOnLeft ? { right: width - tooltipCentre + band / 2 + 4 } : { left: tooltipCentre + band / 2 + 4 }}
        >
          <p className="mb-1 font-medium">{(tooltipLabels ?? labels)[hovered]}</p>
          {series.map((s) => (
            <p key={s.key} className="flex items-center justify-between gap-4">
              <span className="flex items-center gap-1.5 text-muted-foreground">
                <span className="size-2 rounded-sm" style={{ background: s.color }} aria-hidden="true" />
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
