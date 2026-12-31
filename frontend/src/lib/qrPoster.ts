import { COMPANY } from '@/lib/company'

/** Opens a plain page with a heading and the code, and prints it. */
export function printQrPoster(poster: {
  title: string
  heading: string
  subheading?: string
  lead: string
  foot: string
  qrDataUrl: string
  alt: string
}) {
  const page = window.open('', '_blank', 'width=600,height=800')
  if (!page) return
  const doc = page.document
  doc.title = poster.title
  doc.body.style.cssText = 'font-family: system-ui, sans-serif; text-align: center; padding: 48px 24px;'
  const line = (tag: string, text: string, fontSize?: string) => {
    const element = doc.createElement(tag)
    element.textContent = text
    if (fontSize) element.style.fontSize = fontSize
    return element
  }
  const image = doc.createElement('img')
  image.src = poster.qrDataUrl
  image.alt = poster.alt
  image.style.cssText = 'width: 360px; height: 360px; margin: 24px auto; display: block;'
  doc.body.append(
    line('h1', poster.heading),
    ...(poster.subheading ? [line('p', poster.subheading, '22px')] : []),
    line('p', poster.lead, '20px'),
    image,
    line('p', poster.foot, '18px'),
    line('p', `Powered by ${COMPANY.name} · www.clinisutra.com`, '13px'),
  )
  image.onload = () => {
    page.focus()
    page.print()
  }
}
