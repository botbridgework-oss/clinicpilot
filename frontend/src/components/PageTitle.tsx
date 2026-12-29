import { useEffect } from 'react'
import { useLocation } from 'react-router'

import { navigationFor } from '@/lib/navigation'

const PUBLIC: Record<string, string> = {
  '/login': 'Vaidyora: clinic software for doctors in India',
  '/features': 'Features: appointments, queue, prescriptions and billing | Vaidyora',
  '/find-a-doctor': 'Find a doctor and book online | Vaidyora',
  '/register-clinic': 'Register your clinic | Vaidyora',
  '/contact': 'Contact us | Vaidyora',
}

/** Names the browser tab, and what search engines show, after the page that is open. */
export function PageTitle() {
  const { pathname } = useLocation()
  useEffect(() => {
    const section = navigationFor({ role: 'DOCTOR', owner: true })
      .flatMap((group) => group.items)
      .find((item) => (item.exact ? pathname === item.to : pathname.startsWith(item.to)))
    document.title = PUBLIC[pathname] ?? (section ? `${section.label} | Vaidyora` : 'Vaidyora')
  }, [pathname])
  return null
}
