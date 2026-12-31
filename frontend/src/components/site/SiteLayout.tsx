import { ArrowRight, ChevronDown, Mail, MapPin, Menu, MessageCircle, Phone, Stethoscope, X } from 'lucide-react'
import { useEffect, useState, type ReactNode } from 'react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'

import { BEAT, HeartbeatLine } from '@/components/HeartbeatLine'
import { FEATURES } from '@/components/site/features'
import { useAuth } from '@/hooks/useAuth'
import { usePopover } from '@/hooks/usePopover'
import { COMPANY, mailto, whatsappLink } from '@/lib/company'
import { SHOW_LEGAL } from '@/lib/legal'
import { TONES } from '@/lib/tones'
import { cn } from '@/lib/utils'

const PAGES = [
  { to: '/features', label: 'Features' },
  { to: '/demo', label: 'Watch the demo' },
  { to: '/find-a-doctor', label: 'Find a doctor' },
  { to: '/contact', label: 'Contact' },
]

/** The default focus ring is teal, which cannot be seen on the dark footer. */
const FOCUS = 'rounded-md focus-visible:outline-white'
const WHITE_BUTTON = cn(
  FOCUS,
  'inline-flex h-10 items-center justify-center gap-2 bg-white px-5 text-sm font-semibold text-brand-deep transition-colors hover:bg-[#c9f0e8]',
)

/** The same two for the light header. */
const LIGHT_FOCUS = 'rounded-md'
const TEAL_BUTTON =
  'inline-flex h-10 items-center justify-center gap-2 rounded-md bg-primary px-5 text-sm font-semibold text-white transition-colors hover:bg-primary-hover'

/** The header and footer around the public pages: sign-in, registration, features and contact. */
export function SiteLayout() {
  const { pathname, hash } = useLocation()

  useEffect(() => {
    const target = hash ? document.getElementById(hash.slice(1)) : null
    if (target) target.scrollIntoView()
    // Not returned: some browsers return a promise from scrollTo, and React
    // would treat a returned value as this effect's clean-up function.
    else window.scrollTo(0, 0)
  }, [pathname, hash])

  return (
    <div className="flex min-h-dvh flex-col bg-card">
      <SiteHeader key={pathname + hash} />
      <div className="flex flex-1 flex-col">
        <Outlet />
      </div>
      <SiteFooter />
      <WhatsAppButton />
    </div>
  )
}

function Brand({ light = false }: { light?: boolean }) {
  return (
    <Link to="/features" className={cn(light ? LIGHT_FOCUS : FOCUS, 'flex items-center gap-3')}>
      <span
        className={cn(
          'flex size-10 items-center justify-center rounded-xl',
          light ? 'bg-primary text-white' : 'bg-white text-brand-deep',
        )}
      >
        <Stethoscope className="size-6" aria-hidden="true" />
      </span>
      <span className="text-xl font-semibold tracking-tight">{COMPANY.name}</span>
    </Link>
  )
}

/** Remounted on every page (see key above), which also closes the phone menu. */
function SiteHeader() {
  const { user } = useAuth()
  const [open, setOpen] = useState(false)

  return (
    <header className="sticky top-0 z-30 border-b border-border bg-card/95 text-foreground backdrop-blur">
      <div className="mx-auto flex h-18 max-w-6xl items-center justify-between gap-5 px-4 sm:px-8">
        <Brand light />
        <HeaderPulse />

        <nav aria-label="Website" className="hidden shrink-0 items-center gap-5 md:flex lg:gap-8">
          <FeaturesMenu />
          <HeaderLink to="/find-a-doctor" label="Find a doctor" />
          <HeaderLink to="/contact" label="Contact" />
          {user ? (
            <Link to="/" className={TEAL_BUTTON}>
              Open dashboard
            </Link>
          ) : (
            <>
              <HeaderLink to="/login" label="Sign in" />
              <Link to="/register-clinic" className={cn(TEAL_BUTTON, 'group')}>
                Register clinic
                <ArrowRight className="size-4 transition-transform group-hover:translate-x-1" aria-hidden="true" />
              </Link>
            </>
          )}
        </nav>

        <button
          type="button"
          aria-label={open ? 'Close menu' : 'Open menu'}
          aria-expanded={open}
          className={cn(LIGHT_FOCUS, 'flex size-11 items-center justify-center hover:bg-muted md:hidden')}
          onClick={() => setOpen((current) => !current)}
        >
          {open ? <X className="size-6" aria-hidden="true" /> : <Menu className="size-6" aria-hidden="true" />}
        </button>
      </div>

      {open && (
        <nav
          aria-label="Website menu"
          className="absolute inset-x-0 top-full flex flex-col border-b border-border bg-card px-4 pb-6 shadow-xl md:hidden"
        >
          {[...PAGES, user ? { to: '/', label: 'Open dashboard' } : { to: '/login', label: 'Sign in' }].map((page) => (
            <Link
              key={page.to}
              to={page.to}
              onClick={() => setOpen(false)}
              className={cn(LIGHT_FOCUS, 'border-b border-border py-4 text-lg font-medium')}
            >
              {page.label}
            </Link>
          ))}
          {!user && (
            <Link to="/register-clinic" onClick={() => setOpen(false)} className={cn(TEAL_BUTTON, 'mt-5 h-12 text-base')}>
              Register clinic
            </Link>
          )}
        </nav>
      )}
    </header>
  )
}

/** "Features": opens a panel of everything the product does, each line leading to its part of the page. */
function FeaturesMenu() {
  const { open, toggle, close, containerRef } = usePopover<HTMLDivElement>()
  const { pathname } = useLocation()
  const here = pathname === '/features'
  return (
    <div ref={containerRef}>
      <button
        type="button"
        aria-expanded={open}
        aria-controls="features-menu"
        onClick={toggle}
        className={cn(
          LIGHT_FOCUS,
          'flex items-center gap-1.5 py-2 text-sm font-medium underline-offset-8 transition-colors',
          here || open ? 'text-foreground' : 'text-muted-foreground hover:text-foreground',
          here && 'underline decoration-primary decoration-2',
        )}
      >
        Features
        <ChevronDown className={cn('size-4 transition-transform', open && 'rotate-180')} aria-hidden="true" />
      </button>
      {open && (
        <div id="features-menu" className="site-menu absolute inset-x-0 top-full px-4 sm:px-8">
          <div className="mx-auto max-w-6xl rounded-b-2xl bg-card p-4 text-foreground shadow-2xl">
            <ul className="grid grid-cols-2 gap-1 lg:grid-cols-4">
              {FEATURES.map(({ id, icon: Icon, tone, title, short }) => (
                <li key={id}>
                  <Link
                    to={`/features#${id}`}
                    onClick={close}
                    className="group flex h-full gap-3 rounded-xl p-3 transition-colors hover:bg-primary-soft"
                  >
                    <span
                      aria-hidden="true"
                      className={cn('flex size-10 shrink-0 items-center justify-center rounded-lg', TONES[tone].solid)}
                    >
                      <Icon className="size-5" />
                    </span>
                    <span>
                      <span className="block font-semibold group-hover:text-primary-hover">{title}</span>
                      <span className="mt-0.5 block text-sm text-muted-foreground">{short}</span>
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
            <Link
              to="/features"
              onClick={close}
              className="mt-3 flex items-center gap-2 rounded-lg border-t border-border px-3 pb-1 pt-4 text-sm font-semibold text-primary hover:text-primary-hover"
            >
              See how it all works
              <ArrowRight className="size-4" aria-hidden="true" />
            </Link>
          </div>
        </div>
      )}
    </div>
  )
}

/** Decoration: a heartbeat that draws itself between the name and the menu when a page opens. */
function HeaderPulse() {
  return (
    <div aria-hidden="true" className="site-pulse flex min-w-0 flex-1 items-center text-primary md:invisible lg:visible">
      <span className="site-pulse-lead h-0.5 flex-1 bg-current" />
      <svg viewBox="0 0 160 64" className="h-10 w-25 shrink-0" fill="none" stroke="currentColor" strokeWidth="3.2" strokeLinejoin="round">
        <path pathLength={1} d={BEAT} className="site-pulse-beat" />
      </svg>
      <span className="site-pulse-tail h-0.5 flex-1 bg-current" />
    </div>
  )
}

function HeaderLink({ to, label }: { to: string; label: string }) {
  return (
    <NavLink
      to={to}
      className={({ isActive }) =>
        cn(
          LIGHT_FOCUS,
          'py-2 text-sm font-medium underline-offset-8 transition-colors',
          isActive ? 'text-foreground underline decoration-primary decoration-2' : 'text-muted-foreground hover:text-foreground',
        )
      }
    >
      {label}
    </NavLink>
  )
}

function SiteFooter() {
  const { user } = useAuth()
  return (
    <footer className="relative overflow-hidden bg-brand-deep text-white">
      <HeartbeatLine className="h-20" />
      <div className="mx-auto max-w-6xl px-4 pb-8 pt-10 sm:px-8">
        <div className="flex flex-col gap-6 border-b border-white/15 pb-10 md:flex-row md:items-center md:justify-between">
          <p className="max-w-lg text-2xl font-semibold leading-snug tracking-tight text-balance sm:text-3xl">
            Ready for a calmer day at your clinic?
          </p>
          <Link to={user ? '/' : '/register-clinic'} className={cn(WHITE_BUTTON, 'h-12 shrink-0 px-6 text-base')}>
            {user ? 'Open dashboard' : 'Register your clinic'}
            <ArrowRight className="size-5" aria-hidden="true" />
          </Link>
        </div>

        <div className="grid gap-10 py-12 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_1.5fr]">
          <div>
            <Brand />
            <p className="mt-4 max-w-xs leading-relaxed text-white/75">
              Appointments, queue, prescriptions, billing and follow-ups for clinics in India.
            </p>
          </div>
          <FooterColumn title="Product">
            <FooterLink to="/features">All features</FooterLink>
            <FooterLink to="/demo">Demo video</FooterLink>
            <FooterLink to="/find-a-doctor">Find a doctor</FooterLink>
            <FooterLink to="/features#how-to-start">How to start</FooterLink>
            <FooterLink to="/features#questions">Common questions</FooterLink>
          </FooterColumn>
          <FooterColumn title="Your account">
            <FooterLink to="/login">Clinic sign-in</FooterLink>
            <FooterLink to="/register-clinic">New clinic</FooterLink>
            <FooterLink to="/contact">Get help</FooterLink>
          </FooterColumn>
          <FooterColumn title="Talk to us">
            <li className="flex gap-3">
              <Mail className="mt-0.5 size-5 shrink-0 text-[#5fd4bf]" aria-hidden="true" />
              <a href={mailto('Clinisutra enquiry')} className={cn(FOCUS, 'min-w-0 break-words text-white/75 hover:text-white')}>
                {COMPANY.email}
              </a>
            </li>
            {COMPANY.phone && (
              <li className="flex gap-3">
                <Phone className="mt-0.5 size-5 shrink-0 text-[#5fd4bf]" aria-hidden="true" />
                <a href={`tel:${COMPANY.phone.replace(/\s/g, '')}`} className={cn(FOCUS, 'text-white/75 hover:text-white')}>
                  {COMPANY.phone}
                </a>
              </li>
            )}
            {COMPANY.location && (
              <li className="flex gap-3 text-white/75">
                <MapPin className="mt-0.5 size-5 shrink-0 text-[#5fd4bf]" aria-hidden="true" />
                {COMPANY.location}
              </li>
            )}
          </FooterColumn>
        </div>

        <div className="flex flex-wrap gap-x-6 gap-y-2 border-t border-white/15 pt-6 text-sm text-white/70">
          <p>
            © {new Date().getFullYear()} {COMPANY.name}
          </p>
          {SHOW_LEGAL && (
            <>
              <Link to="/privacy" className={cn(FOCUS, 'hover:text-white')}>
                Privacy policy
              </Link>
              <Link to="/terms" className={cn(FOCUS, 'hover:text-white')}>
                Terms of use
              </Link>
            </>
          )}
        </div>
      </div>
    </footer>
  )
}

/** Stays in the corner of every website page, once lib/company.ts has a number. */
export function WhatsAppButton({ number }: { number?: string }) {
  const link = whatsappLink('Hello, I have a question about Clinisutra for my clinic.', number)
  if (!link) return null
  return (
    <a
      href={link}
      target="_blank"
      rel="noreferrer"
      className="fixed bottom-5 right-4 z-20 flex h-12 items-center gap-2 rounded-full bg-[#0b7a3b] px-5 font-semibold text-white shadow-lg transition-colors hover:bg-[#09632f] sm:right-6"
    >
      <MessageCircle className="size-5" aria-hidden="true" />
      Chat on WhatsApp
    </a>
  )
}

function FooterColumn({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div>
      <h2 className="font-semibold">{title}</h2>
      <ul className="mt-4 space-y-3">{children}</ul>
    </div>
  )
}

function FooterLink({ to, children }: { to: string; children: string }) {
  return (
    <li>
      <Link to={to} className={cn(FOCUS, 'text-white/75 transition-colors hover:text-white')}>
        {children}
      </Link>
    </li>
  )
}
