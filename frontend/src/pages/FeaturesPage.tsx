import type { ReactNode } from 'react'
import { Link, useLocation } from 'react-router'

import { FEATURES } from '@/components/site/features'
import { SiteHero } from '@/components/site/SiteHero'
import { TONES } from '@/lib/tones'
import { cn } from '@/lib/utils'

const STEPS = [
  { title: 'Register', text: 'Enter your details and confirm your email with a 6-digit code.' },
  { title: 'Add your clinic', text: 'Name, address, fee and working hours.' },
  { title: 'Start seeing patients', text: 'You land on your dashboard. Add staff whenever you are ready.' },
]

const QUESTIONS: { question: string; answer: ReactNode }[] = [
  {
    question: 'Can another clinic see my patients?',
    answer: 'No. Each clinic has its own records, and only staff of that clinic can open them.',
  },
  {
    question: 'Do I need to install anything?',
    answer: 'No. It runs in the browser on a computer, tablet or phone.',
  },
  {
    question: 'I forgot my password. What do I do?',
    answer: (
      <>
        Staff can ask their clinic owner to set a new one. Clinic owners can{' '}
        <Link to="/contact" className="font-medium text-primary hover:underline">
          contact us
        </Link>
        .
      </>
    ),
  },
  {
    question: 'I am a patient. How do I book?',
    answer: 'Scan the QR code at your clinic, or use the booking link your clinic gave you.',
  },
]

/** /features: what the product does, how to start, and common questions. */
export function FeaturesPage() {
  // The CSS :target style misses links followed inside the app, so the chosen feature is read from the address.
  const { hash } = useLocation()
  return (
    <main>
      <SiteHero
        title={
          <>
            Run your clinic’s whole day <em>from one screen</em>
          </>
        }
        text="Appointments, queue, prescriptions, billing and follow-ups, made for doctors and reception in India."
      >
        <div className="mt-8 flex flex-wrap justify-center gap-3">
          <Link
            to="/register-clinic"
            className="inline-flex h-12 items-center rounded-lg bg-white px-6 font-semibold text-brand-deep hover:bg-primary-soft focus-visible:outline-white"
          >
            Register your clinic
          </Link>
          <Link
            to="/contact"
            className="inline-flex h-12 items-center rounded-lg bg-white/15 px-6 font-semibold hover:bg-white/25 focus-visible:outline-white"
          >
            Talk to us
          </Link>
        </div>
      </SiteHero>

      <section className="mx-auto max-w-6xl px-4 py-16 sm:px-8">
        <h2 className="text-3xl font-bold tracking-tight">Everything between check-in and follow-up</h2>
        <ul className="mt-8 grid gap-4 sm:grid-cols-2">
          {FEATURES.map(({ id, icon: Icon, tone, title, text }) => (
            <li
              key={id}
              id={id}
              className={cn(
                'flex scroll-mt-28 gap-4 rounded-xl border p-5',
                TONES[tone].card,
                hash === `#${id}` && 'outline-3 outline-primary',
              )}
            >
              <span aria-hidden="true" className={cn('flex size-11 shrink-0 items-center justify-center rounded-xl', TONES[tone].solid)}>
                <Icon className="size-5" />
              </span>
              <div>
                <h3 className="font-semibold">{title}</h3>
                <p className="mt-1 leading-relaxed text-foreground/75">{text}</p>
              </div>
            </li>
          ))}
        </ul>
      </section>

      <section id="how-to-start" className="scroll-mt-18 bg-primary-soft">
        <div className="mx-auto max-w-6xl px-4 py-16 sm:px-8">
          <h2 className="text-3xl font-bold tracking-tight">How to start</h2>
          <ol className="mt-8 grid gap-8 sm:grid-cols-3">
            {STEPS.map(({ title, text }, index) => (
              <li key={title}>
                <span className="flex size-11 items-center justify-center rounded-full bg-primary text-lg font-bold tabular-nums text-white">{index + 1}</span>
                <h3 className="mt-4 text-lg font-semibold">{title}</h3>
                <p className="mt-1 leading-relaxed text-muted-foreground">{text}</p>
              </li>
            ))}
          </ol>
        </div>
      </section>

      <section id="questions" className="mx-auto max-w-3xl scroll-mt-18 px-4 py-16 sm:px-8">
        <h2 className="text-3xl font-bold tracking-tight">Common questions</h2>
        <div className="mt-6 divide-y divide-border border-y border-border">
          {QUESTIONS.map(({ question, answer }) => (
            <details key={question} className="py-4">
              <summary className="cursor-pointer font-medium">{question}</summary>
              <p className="mt-2 leading-relaxed text-muted-foreground">{answer}</p>
            </details>
          ))}
        </div>
      </section>
    </main>
  )
}
