import { LogOut, Menu, Stethoscope, X } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'

import { GlobalSearch } from '@/components/GlobalSearch'
import { NotificationBell } from '@/components/NotificationBell'
import { useAuth } from '@/hooks/useAuth'
import { useClinic } from '@/hooks/useClinic'
import { usePopover } from '@/hooks/usePopover'
import { initials, navigationFor, roleLabel } from '@/lib/navigation'
import { TONES } from '@/lib/tones'
import { cn } from '@/lib/utils'
import type { UserInfo } from '@/services/auth'

/**
 * The frame around every signed-in page: a sidebar with the role's menu
 * (a slide-in drawer on phones and tablets) and a top bar with patient
 * search, notifications and the user menu. The clinic's own name is the
 * branding, taken from its profile.
 */
export function AppLayout() {
  const { user, logout } = useAuth()
  const clinic = useClinic()
  const location = useLocation()
  const [drawerOpen, setDrawerOpen] = useState(false)

  // Following a link in the drawer closes it.
  useEffect(() => setDrawerOpen(false), [location.pathname])

  // Escape closes the drawer; the page behind does not scroll while it is open.
  useEffect(() => {
    if (!drawerOpen) return
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setDrawerOpen(false)
    }
    document.addEventListener('keydown', onKeyDown)
    const previous = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.removeEventListener('keydown', onKeyDown)
      document.body.style.overflow = previous
    }
  }, [drawerOpen])

  if (!user) return null
  const clinicName = clinic.data?.name ?? user.clinicName
  const demoMode = clinic.data?.demoMode ?? false

  return (
    <div className="min-h-dvh lg:flex">
      {/* Sidebar: always visible on large screens */}
      <aside className="hidden w-64 shrink-0 bg-brand-deep text-white lg:block">
        <div className="sticky top-0 flex h-dvh flex-col">
          <Sidebar user={user} clinicName={clinicName} />
        </div>
      </aside>

      {/* Drawer: the same sidebar, sliding in on smaller screens */}
      {drawerOpen && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <div className="absolute inset-0 bg-foreground/40" onClick={() => setDrawerOpen(false)} aria-hidden="true" />
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Menu"
            className="absolute inset-y-0 left-0 flex w-72 max-w-[85vw] flex-col bg-brand-deep text-white shadow-xl"
          >
            <button
              type="button"
              aria-label="Close menu"
              autoFocus
              onClick={() => setDrawerOpen(false)}
              className="absolute right-2 top-3 flex size-10 items-center justify-center rounded-md hover:bg-muted"
            >
              <X className="size-5" aria-hidden="true" />
            </button>
            <Sidebar user={user} clinicName={clinicName} />
          </div>
        </div>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        {demoMode && (
          <p role="status" className="bg-warning-soft px-4 py-1.5 text-center text-xs font-medium text-warning">
            Demo mode: this clinic's data is synthetic and WhatsApp messages are simulated.
          </p>
        )}

        <header className="sticky top-0 z-20 flex h-16 items-center gap-2 border-b border-border bg-card px-3 sm:px-6">
          <button
            type="button"
            aria-label="Open menu"
            aria-expanded={drawerOpen}
            onClick={() => setDrawerOpen(true)}
            className="flex size-10 shrink-0 items-center justify-center rounded-md hover:bg-muted lg:hidden"
          >
            <Menu className="size-5" aria-hidden="true" />
          </button>
          <div className="min-w-0 flex-1">
            <GlobalSearch />
          </div>
          <NotificationBell />
          <UserMenu user={user} clinicName={clinicName} onSignOut={logout} />
        </header>

        <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-5 sm:px-6 lg:py-8">
          <Outlet />
        </main>
      </div>
    </div>
  )
}

function Sidebar({ user, clinicName }: { user: UserInfo; clinicName: string }) {
  return (
    <>
      <Link to="/" className="flex h-16 shrink-0 items-center gap-3 border-b border-white/15 px-5 focus-visible:outline-white">
        <span className="flex size-9 shrink-0 items-center justify-center rounded-lg bg-white text-brand-deep">
          <Stethoscope className="size-5" aria-hidden="true" />
        </span>
        <span className="min-w-0">
          <span className="block truncate text-sm font-semibold leading-tight">{clinicName}</span>
          <span className="block text-xs text-white/70">Clinisutra</span>
        </span>
      </Link>
      <nav aria-label="Main" className="flex-1 space-y-5 overflow-y-auto p-3">
        {navigationFor(user).map((group) => (
          <div key={group.heading ?? 'main'}>
            {group.heading && (
              <p className="mb-1 px-3 text-xs font-semibold uppercase tracking-wide text-white/60">
                {group.heading}
              </p>
            )}
            <ul className="space-y-1">
              {group.items.map((item) => (
                <li key={item.to}>
                  <NavLink
                    to={item.to}
                    end={item.exact}
                    className={({ isActive }) =>
                      cn(
                        'flex min-h-11 items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors focus-visible:outline-white',
                        isActive
                          ? 'bg-white text-brand-deep'
                          : 'text-white/80 hover:bg-white/10 hover:text-white',
                      )
                    }
                  >
                    {({ isActive }) => (
                      <>
                        <item.icon className={cn('size-5 shrink-0', !isActive && TONES[item.tone].onDark)} aria-hidden="true" />
                        {item.label}
                      </>
                    )}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>
    </>
  )
}

function UserMenu({ user, clinicName, onSignOut }: { user: UserInfo; clinicName: string; onSignOut: () => void }) {
  const { open, toggle, close, containerRef } = usePopover<HTMLDivElement>()

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        aria-label={`Account: ${user.fullName}`}
        aria-expanded={open}
        aria-haspopup="true"
        onClick={toggle}
        className="flex items-center gap-2 rounded-md p-1 hover:bg-muted sm:pr-2"
      >
        <span className="flex size-8 shrink-0 items-center justify-center rounded-full bg-primary text-xs font-semibold text-white">
          {initials(user.fullName)}
        </span>
        <span className="hidden max-w-40 truncate text-sm font-medium sm:block">{user.fullName}</span>
      </button>

      {open && (
        <div
          role="region"
          aria-label="Account"
          className="absolute right-0 top-full z-30 mt-1 w-64 max-w-[calc(100vw-1.5rem)] overflow-hidden rounded-md border border-border bg-card shadow-lg"
        >
          <div className="border-b border-border px-4 py-3">
            <p className="truncate text-sm font-semibold">{user.fullName}</p>
            <p className="text-sm text-muted-foreground">{roleLabel(user)}</p>
            <p className="truncate text-sm text-muted-foreground">{clinicName}</p>
          </div>
          {user.role === 'DOCTOR' && (
            <Link to="/settings/clinic" onClick={close} className="block px-4 py-2.5 text-sm hover:bg-muted">
              Clinic profile
            </Link>
          )}
          <button
            type="button"
            onClick={() => {
              close()
              onSignOut()
            }}
            className="flex w-full items-center gap-2 border-t border-border px-4 py-2.5 text-left text-sm hover:bg-muted"
          >
            <LogOut className="size-4" aria-hidden="true" />
            Sign out
          </button>
        </div>
      )}
    </div>
  )
}
