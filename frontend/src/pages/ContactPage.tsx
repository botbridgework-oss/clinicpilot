import { ArrowRight, Building2, KeyRound, LifeBuoy, Mail, MapPin, Phone, type LucideIcon } from 'lucide-react'

import { SiteHero } from '@/components/site/SiteHero'
import { COMPANY, mailto } from '@/lib/company'
import { TONES, type Tone } from '@/lib/tones'
import { cn } from '@/lib/utils'

const TOPICS: { title: string; text: string; subject: string; icon: LucideIcon; tone: Tone }[] = [
  { title: 'Starting with a new clinic', text: 'Questions before you register, or a demonstration.', subject: 'New clinic enquiry', icon: Building2, tone: 'teal' },
  { title: 'Help with signing in', text: 'Clinic owners who cannot sign in, even after “Forgot password?”.', subject: 'Help signing in', icon: KeyRound, tone: 'violet' },
  { title: 'Something is not working', text: 'Tell us the page and what you were doing.', subject: 'Problem report', icon: LifeBuoy, tone: 'orange' },
]

/** /contact: how to reach the company. The details come from lib/company.ts. */
export function ContactPage() {
  return (
    <main>
      <SiteHero
        title={
          <>
            Contact <em>us</em>
          </>
        }
        text="Write to us about your clinic. Choose a topic to start an email, or use the address directly."
      />
      <div className="mx-auto w-full max-w-6xl px-4 py-12 sm:px-8 sm:py-16">
      <div className="grid gap-10 lg:grid-cols-[2fr_1fr]">
        <ul className="space-y-4">
          {TOPICS.map(({ title, text, subject, icon: Icon, tone }) => (
            <li key={title}>
              <a
                href={mailto(subject)}
                className={cn('group flex items-center gap-4 rounded-xl border p-5 transition-shadow hover:shadow-md', TONES[tone].card)}>
                <span aria-hidden="true" className={cn('flex size-11 shrink-0 items-center justify-center rounded-xl', TONES[tone].solid)}>
                  <Icon className="size-5" />
                </span>
                <span className="flex-1">
                  <span className="block font-semibold">{title}</span>
                  <span className="mt-0.5 block text-foreground/75">{text}</span>
                </span>
                <ArrowRight className="size-5 shrink-0 text-muted-foreground group-hover:text-primary" aria-hidden="true" />
              </a>
            </li>
          ))}
        </ul>

        <address className="space-y-5 not-italic">
          <p className="flex gap-3">
            <Mail className="mt-0.5 size-5 shrink-0 text-primary" aria-hidden="true" />
            <span className="min-w-0">
              <span className="block text-sm text-muted-foreground">Email</span>
              <a href={mailto('Clinisutra enquiry')} className="font-medium break-words hover:underline">
                {COMPANY.email}
              </a>
            </span>
          </p>
          {COMPANY.phone && (
            <p className="flex gap-3">
              <Phone className="mt-0.5 size-5 shrink-0 text-primary" aria-hidden="true" />
              <span>
                <span className="block text-sm text-muted-foreground">Phone</span>
                <a href={`tel:${COMPANY.phone.replace(/\s/g, '')}`} className="font-medium hover:underline">
                  {COMPANY.phone}
                </a>
              </span>
            </p>
          )}
          {COMPANY.location && (
            <p className="flex gap-3">
              <MapPin className="mt-0.5 size-5 shrink-0 text-primary" aria-hidden="true" />
              <span>
                <span className="block text-sm text-muted-foreground">Location</span>
                <span className="font-medium">{COMPANY.location}</span>
              </span>
            </p>
          )}
        </address>
      </div>

      <p className="mt-12 max-w-2xl rounded-md bg-muted px-4 py-3 text-sm leading-relaxed">
        <span className="font-semibold">Are you a patient?</span> Please call your clinic about appointments or
        treatment. Do not email us medical details or passwords.
      </p>
      </div>
    </main>
  )
}
