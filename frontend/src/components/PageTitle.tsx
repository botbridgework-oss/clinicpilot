import { useEffect } from 'react'
import { useLocation } from 'react-router'

import { navigationFor } from '@/lib/navigation'

const PUBLIC: Record<string, string> = {
  '/login': 'Clinisutra: clinic software for doctors in India',
  '/features': 'Features: appointments, queue, prescriptions and billing | Clinisutra',
  '/demo': 'Watch the demo: how Clinisutra works | Clinisutra',
  '/find-a-doctor': 'Find a doctor and book online | Clinisutra',
  '/register-clinic': 'Register your clinic | Clinisutra',
  '/forgot-password': 'Forgot your password? | Clinisutra',
  '/privacy': 'Privacy policy | Clinisutra',
  '/terms': 'Terms of use | Clinisutra',
  '/contact': 'Contact us | Clinisutra',
}

/** Names the browser tab, and what search engines show, after the page that is open. */
export function PageTitle() {
  const { pathname } = useLocation()
  useEffect(() => {
    const section = navigationFor({ role: 'DOCTOR', owner: true })
      .flatMap((group) => group.items)
      .find((item) => (item.exact ? pathname === item.to : pathname.startsWith(item.to)))
    document.title = PUBLIC[pathname] ?? (section ? `${section.label} | Clinisutra` : 'Clinisutra')
  }, [pathname])
  return null
}
