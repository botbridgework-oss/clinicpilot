/**
 * One colour for each part of the product, used wherever that part appears:
 * its menu icon, its page heading and its numbers on the dashboard.
 */
export type Tone = 'teal' | 'amber' | 'blue' | 'violet' | 'fuchsia' | 'green' | 'orange' | 'indigo' | 'rose'

export const TONES: Record<
  Tone,
  {
    /** A solid icon tile. */
    solid: string
    /** A tinted card with its border. */
    card: string
    /** A soft tile with coloured text. */
    soft: string
    /** An icon on the dark menu. */
    onDark: string
  }
> = {
  teal: { solid: 'bg-teal-700 text-white', card: 'border-teal-200 bg-teal-50', soft: 'bg-teal-100 text-teal-900', onDark: 'text-teal-300' },
  amber: { solid: 'bg-amber-700 text-white', card: 'border-amber-200 bg-amber-50', soft: 'bg-amber-100 text-amber-900', onDark: 'text-amber-300' },
  blue: { solid: 'bg-blue-700 text-white', card: 'border-blue-200 bg-blue-50', soft: 'bg-blue-100 text-blue-900', onDark: 'text-sky-300' },
  violet: { solid: 'bg-violet-700 text-white', card: 'border-violet-200 bg-violet-50', soft: 'bg-violet-100 text-violet-900', onDark: 'text-violet-300' },
  fuchsia: { solid: 'bg-fuchsia-700 text-white', card: 'border-fuchsia-200 bg-fuchsia-50', soft: 'bg-fuchsia-100 text-fuchsia-900', onDark: 'text-fuchsia-300' },
  green: { solid: 'bg-green-700 text-white', card: 'border-green-200 bg-green-50', soft: 'bg-green-100 text-green-900', onDark: 'text-lime-300' },
  orange: { solid: 'bg-orange-700 text-white', card: 'border-orange-200 bg-orange-50', soft: 'bg-orange-100 text-orange-900', onDark: 'text-orange-300' },
  indigo: { solid: 'bg-indigo-700 text-white', card: 'border-indigo-200 bg-indigo-50', soft: 'bg-indigo-100 text-indigo-900', onDark: 'text-indigo-300' },
  rose: { solid: 'bg-rose-700 text-white', card: 'border-rose-200 bg-rose-50', soft: 'bg-rose-100 text-rose-900', onDark: 'text-rose-300' },
}

const PEOPLE: Tone[] = ['blue', 'violet', 'teal', 'orange', 'fuchsia', 'green', 'indigo', 'rose']

/** The same person always gets the same colour. */
export function toneFor(name: string): Tone {
  let sum = 0
  for (const letter of name) sum = (sum * 31 + letter.charCodeAt(0)) % 9973
  return PEOPLE[sum % PEOPLE.length]
}
