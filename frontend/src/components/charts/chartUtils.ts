import { useEffect, useRef, useState } from 'react'

export interface ChartSeries {
  key: string
  label: string
  /** A CSS colour, normally a theme variable such as var(--color-series-1). */
  color: string
  values: number[]
}

/**
 * Round axis values from zero up to at least `max`: 0, 500, 1000, 1500...
 * Steps are 1, 2, 2.5 or 5 times a power of ten.
 */
export function niceTicks(max: number, targetCount = 4): number[] {
  if (!(max > 0)) return [0, 1]
  const rough = max / targetCount
  const magnitude = 10 ** Math.floor(Math.log10(rough))
  const step = [1, 2, 2.5, 5, 10].map((m) => m * magnitude).find((candidate) => candidate >= rough) ?? rough
  const ticks: number[] = []
  for (let value = 0; value < max + step; value += step) {
    ticks.push(Number(value.toFixed(6)))
    if (value >= max) break
  }
  return ticks
}

/** Indices of the x labels to draw so that about `maxLabels` appear, always including the first and last. */
export function labelIndices(count: number, maxLabels: number): number[] {
  if (count <= maxLabels) return Array.from({ length: count }, (_, index) => index)
  const step = (count - 1) / (maxLabels - 1)
  return [...new Set(Array.from({ length: maxLabels }, (_, index) => Math.round(index * step)))]
}

/** Moves two label positions apart until they are at least `gap` apart, keeping them inside [min, max]. */
export function separate(a: number, b: number, gap: number, min: number, max: number): [number, number] {
  if (Math.abs(a - b) >= gap) return [a, b]
  const middle = (a + b) / 2
  let low = middle - gap / 2
  let high = middle + gap / 2
  if (low < min) {
    high += min - low
    low = min
  }
  if (high > max) {
    low -= high - max
    high = max
  }
  return a <= b ? [low, high] : [high, low]
}

/** The rendered width of an element, so the chart can be drawn at real pixels. */
export function useElementWidth<T extends HTMLElement>(fallback: number) {
  const ref = useRef<T>(null)
  const [width, setWidth] = useState(fallback)

  useEffect(() => {
    const element = ref.current
    if (!element) return
    const measure = () => {
      const measured = element.getBoundingClientRect().width
      if (measured > 0) setWidth(measured)
    }
    measure()
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(measure)
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  return [ref, width] as const
}
