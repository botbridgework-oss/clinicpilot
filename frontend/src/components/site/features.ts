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

/** The product's features: `short` for the header menu, `text` for the Features page. */
// Only what the product does today. Add a line here when a feature ships.
export const FEATURES: { id: string; icon: LucideIcon; title: string; short: string; text: string }[] = [
  { id: 'appointments', icon: CalendarDays, title: 'Appointments', short: 'Book by doctor and time', text: 'Book by doctor and time. The same slot can never be given to two patients.' },
  { id: 'queue', icon: ListOrdered, title: 'Live queue', short: 'Tokens and who is next', text: 'Tokens at check-in, so reception and doctor see who is next.' },
  { id: 'online-booking', icon: QrCode, title: 'QR and online booking', short: 'Patients book from their phone', text: 'Patients scan your clinic’s code to register or book from their own phone.' },
  { id: 'prescriptions', icon: FileText, title: 'Prescriptions', short: 'Type, sign and print', text: 'Medicine names appear as the doctor types. Sign, then print a clean A4 page.' },
  { id: 'billing', icon: IndianRupee, title: 'Billing', short: 'Payments and dues', text: 'Record cash and digital payments, and see what is still due.' },
  { id: 'follow-ups', icon: RotateCcw, title: 'Follow-ups', short: 'Who is due back', text: 'See who is due back, who is overdue, and what was said when you contacted them.' },
  { id: 'reports', icon: BarChart3, title: 'Reports', short: 'Visits and collections', text: 'Visits, collections and returning patients for any dates you choose.' },
  { id: 'staff', icon: Users, title: 'Staff logins', short: 'Access for your team', text: 'Separate access for doctors and reception, controlled by the clinic owner.' },
]
