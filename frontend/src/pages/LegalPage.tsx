import { SiteHero } from '@/components/site/SiteHero'
import { Alert } from '@/components/StateViews'
import { LEGAL_DATE, LEGAL_IS_DRAFT, type LegalPart } from '@/lib/legal'

/** /privacy and /terms. The wording is in lib/legal.ts. */
export function LegalPage({ title, text, parts }: { title: string; text: string; parts: LegalPart[] }) {
  return (
    <main className="flex-1">
      <SiteHero title={title} text={text} />
      <div className="mx-auto max-w-3xl px-4 py-12 sm:px-8 sm:py-16">
        {LEGAL_IS_DRAFT && (
          <Alert tone="warning" title="Draft: not on the live website">
            A lawyer needs to check this page and fill in the parts in [square brackets].
          </Alert>
        )}
        <p className="mt-6 text-sm text-muted-foreground">Last updated: {LEGAL_DATE}</p>
        {parts.map((part) => (
          <section key={part.title} className="mt-9">
            <h2 className="text-xl font-semibold">{part.title}</h2>
            {part.text.map((paragraph) => (
              <p key={paragraph} className="mt-3 leading-relaxed text-foreground/85">
                {paragraph}
              </p>
            ))}
          </section>
        ))}
      </div>
    </main>
  )
}
