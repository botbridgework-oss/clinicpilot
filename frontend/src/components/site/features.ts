import {
  BarChart3,
  CalendarDays,
  FileText,
  IndianRupee,
  ListOrdered,
  QrCode,
  RotateCcw,
  Users,
  type LucideIcon,
} from 'lucide-react'

import type { Tone } from '@/lib/tones'

/** The product's features: `short` for the header menu, `text` for the Features page. */
// Only what the product does today. Add a line here when a feature ships.
export const FEATURES: { id: string; icon: LucideIcon; tone: Tone; title: string; short: string; text: string }[] = [
  { id: 'appointments', icon: CalendarDays, tone: 'blue', title: 'Appointments', short: 'Book by doctor and time', text: 'Book by doctor and time. The same slot can never be given to two patients.' },
  { id: 'queue', icon: ListOrdered, tone: 'amber', title: 'Live queue', short: 'Tokens and who is next', text: 'Tokens at check-in, so reception and doctor see who is next.' },
  { id: 'online-booking', icon: QrCode, tone: 'indigo', title: 'QR and online booking', short: 'Patients book from their phone', text: 'Patients scan your clinic’s code to register or book from their own phone.' },
  { id: 'prescriptions', icon: FileText, tone: 'teal', title: 'Prescriptions', short: 'Type, sign and print', text: 'Medicine names appear as the doctor types. Sign, then print a clean A4 page.' },
  { id: 'billing', icon: IndianRupee, tone: 'green', title: 'Billing', short: 'Payments and dues', text: 'Record cash and digital payments, and see what is still due.' },
  { id: 'follow-ups', icon: RotateCcw, tone: 'fuchsia', title: 'Follow-ups', short: 'Who is due back', text: 'See who is due back, who is overdue, and what was said when you contacted them.' },
  { id: 'reports', icon: BarChart3, tone: 'orange', title: 'Reports', short: 'Visits and collections', text: 'Visits, collections and returning patients for any dates you choose.' },
  { id: 'staff', icon: Users, tone: 'violet', title: 'Staff logins', short: 'Access for your team', text: 'Separate access for doctors and reception, controlled by the clinic owner.' },
]
