import { Link } from 'react-router'

import { COMPANY } from '@/lib/company'

/** On pages patients open: how another clinic finds out what this one uses. Opens a new tab, so a half-filled form is kept. */
export function PoweredBy() {
  return (
    <p className="text-sm text-muted-foreground">
      Powered by{' '}
      <Link to="/features" target="_blank" className="font-medium text-primary hover:underline">
        {COMPANY.name}
      </Link>
      , software for clinics
    </p>
  )
}
