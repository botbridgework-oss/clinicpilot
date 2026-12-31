/**
 * What the public pages say about the company. Everything here is visible to
 * anyone on the internet. A null line is left off the page.
 */
export const COMPANY: { name: string; email: string; phone: string | null; whatsapp: string | null; location: string | null } = {
  name: 'Clinisutra',
  email: 'botbridge.work@gmail.com',
  phone: null, // e.g. '+91 98123 45678'
  whatsapp: null, // the number doctors can message, e.g. '+91 98123 45678'; null hides every WhatsApp button
  location: 'India',
}

/** A link that starts an email to the company with the subject filled in. */
export function mailto(subject: string): string {
  return `mailto:${COMPANY.email}?subject=${encodeURIComponent(subject)}`
}

/** Opens a WhatsApp chat with the company with a first message filled in, or null when no number is set. */
export function whatsappLink(message: string, number = COMPANY.whatsapp): string | null {
  return number && `https://wa.me/${number.replace(/\D/g, '')}?text=${encodeURIComponent(message)}`
}
