import type { ReactNode } from 'react'

/** The deep teal opening of a public page. In the title, <em> is the highlighted part. */
export function SiteHero({ title, text, children }: { title: ReactNode; text: string; children?: ReactNode }) {
  return (
    <div className="bg-brand-deep px-4 py-12 text-center text-white sm:px-8 sm:py-16">
      <h1 className="mx-auto max-w-3xl text-4xl font-bold leading-[1.1] tracking-tight text-balance sm:text-5xl lg:text-6xl [&_em]:font-serif [&_em]:font-normal [&_em]:text-[#5fd4bf]">
        {title}
      </h1>
      <p className="mx-auto mt-4 max-w-xl leading-relaxed text-white/80 text-balance sm:text-lg">{text}</p>
      {children}
    </div>
  )
}
