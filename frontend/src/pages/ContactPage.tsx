import { ArrowRight, Mail, MapPin, Phone } from 'lucide-react'

import { COMPANY, mailto } from '@/lib/company'

const TOPICS = [
  { title: 'Starting with a new clinic', text: 'Questions before you register, or a demonstration.', subject: 'New clinic enquiry' },
  { title: 'Help with signing in', text: 'Clinic owners who are locked out or forgot their password.', subject: 'Help signing in' },
  { title: 'Something is not working', text: 'Tell us the page and what you were doing.', subject: 'Problem report' },
]

/** /contact: how to reach the company. The details come from lib/company.ts. */
export function ContactPage() {
  return (
    <main className="mx-auto w-full max-w-6xl px-4 py-14 sm:px-8 sm:py-20">
      <h1 className="text-4xl font-semibold tracking-tight">Contact us</h1>
      <p className="mt-3 max-w-xl text-lg leading-relaxed text-muted-foreground">
        Write to us about your clinic. Choose a topic to start an email, or use the address directly.
      </p>

      <div className="mt-12 grid gap-12 lg:grid-cols-[2fr_1fr]">
        <ul className="divide-y divide-border border-y border-border">
          {TOPICS.map(({ title, text, subject }) => (
            <li key={title}>
              <a href={mailto(subject)} className="group flex items-center justify-between gap-6 py-5">
                <span>
                  <span className="block font-semibold group-hover:text-primary">{title}</span>
                  <span className="mt-1 block text-muted-foreground">{text}</span>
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
              <a href={mailto('Vaidyora enquiry')} className="font-medium break-words hover:underline">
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
    </main>
  )
}
