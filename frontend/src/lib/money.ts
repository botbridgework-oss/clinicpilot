const WHOLE = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })
const WITH_PAISE = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
})
const COMPACT = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  notation: 'compact',
  maximumFractionDigits: 1,
})

/** "₹1,700" for whole rupees, "₹1,700.50" when there are paise. Indian digit grouping. */
export function formatRupees(amount: number): string {
  return Number.isInteger(amount) ? WHOLE.format(amount) : WITH_PAISE.format(amount)
}

/** For chart axes: in full below 10,000, compact above ("₹1.5L"). */
export function formatRupeesAxis(amount: number, compact: boolean): string {
  return compact ? COMPACT.format(amount) : WHOLE.format(amount)
}

/** Parses what a person types into an amount field. Returns null if it is not a valid amount. */
export function parseAmount(text: string): number | null {
  const cleaned = text.trim().replace(/,/g, '')
  if (!/^\d{1,7}(\.\d{1,2})?$/.test(cleaned)) return null
  return Number(cleaned)
}
