import { Stethoscope } from 'lucide-react'
import type { ReactNode } from 'react'

import { PoweredBy } from '@/components/site/PoweredBy'

/** The frame of the pages patients open on their own phone: the clinic's name, and no menu. */
export function PublicShell({ title, subtitle, poweredBy = true, children }: {
  title: string
  subtitle?: string
  /** Off on our own pages, which already carry our name. */
  poweredBy?: boolean
  children: ReactNode
}) {
  return (
    <div className="relative flex min-h-dvh justify-center bg-background px-4 py-10">
      {/* A deep teal opening that the first card overlaps. */}
      <div aria-hidden="true" className="absolute inset-x-0 top-0 h-80 bg-brand-deep" />
      <div className="relative flex w-full max-w-md flex-col">
        <div className="mb-6 flex flex-col items-center text-center text-white">
          <span className="flex size-12 items-center justify-center rounded-xl bg-white text-brand-deep">
            <Stethoscope className="size-7" aria-hidden="true" />
          </span>
          <h1 className="mt-4 text-3xl font-bold tracking-tight text-balance">{title}</h1>
          {subtitle && <p className="mt-1 text-white/80">{subtitle}</p>}
        </div>
        {children}
        {poweredBy && (
          <footer className="mt-auto pt-10 text-center">
            <PoweredBy />
          </footer>
        )}
      </div>
    </div>
  )
}
