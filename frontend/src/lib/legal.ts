import { COMPANY } from '@/lib/company'

/**
 * The privacy policy and terms are drafts. Until a lawyer has approved them
 * they can be read only when the website runs on a developer's computer. Then
 * fill in OPERATOR, set the date and change LEGAL_APPROVED to true, and add
 * /privacy and /terms to public/sitemap.xml.
 */
const LEGAL_APPROVED = false
export const SHOW_LEGAL = LEGAL_APPROVED || import.meta.env.DEV
export const LEGAL_IS_DRAFT = !LEGAL_APPROVED
export const LEGAL_DATE = '[date of approval]'

const OPERATOR = '[registered name and address of the business]'

export interface LegalPart {
  title: string
  text: string[]
}

export const PRIVACY: LegalPart[] = [
  {
    title: 'Who we are',
    text: [
      `${COMPANY.name} is software that clinics use to run appointments, the queue, prescriptions, billing and follow-ups. It is operated by ${OPERATOR}.`,
      'Your clinic decides what is recorded about its patients and why. We store and process that information for the clinic. For the accounts of doctors and clinic staff, we decide how the information is used.',
    ],
  },
  {
    title: 'What is recorded',
    text: [
      'Doctors and staff: name, mobile number, email address, role, qualification and registration number, clinic details, and a record of important changes made in the system. Passwords are stored only in a scrambled form that we cannot read.',
      'Patients: name, mobile number, and the details the clinic or the patient enters, such as age, address, appointments, visit notes, prescriptions, bills and answers to follow-up questions.',
    ],
  },
  {
    title: 'How it is used',
    text: [
      'To provide the service to the clinic, to send appointment and follow-up messages where the clinic uses them and the patient has agreed, to send sign-in and verification codes, to keep the service secure, and to help when a clinic asks for support.',
      'We do not sell personal information, and we do not use patient records for advertising.',
    ],
  },
  {
    title: 'Who else handles it',
    text: [
      'We use other companies to run the service: Railway (hosting), Supabase (database), Cloudflare (web address), Brevo (emails) and Meta (WhatsApp messages). They handle information only as needed for that work, and some of it may be stored or processed outside India.',
      'WhatsApp messages contain the patient’s name and appointment details, not a diagnosis or prescription.',
      'A clinic that chooses to be listed in Find a doctor makes its doctor’s name, speciality, clinic address, phone number and hours public.',
      'We may share information if the law requires it.',
    ],
  },
  {
    title: 'How it is protected',
    text: [
      'Connections to the website are encrypted, each clinic can see only its own records, and staff see only what their role allows. No system is completely safe; if a breach affects you or your clinic, we will tell those affected and the authorities as the law requires.',
    ],
  },
  {
    title: 'How long it is kept',
    text: [
      'Clinic and patient records are kept while the clinic uses the service, and afterwards for as long as the law or the clinic’s medical record duties require. [Confirm the period after a clinic leaves.] Clinic registrations that are never finished are cleared after about a week.',
    ],
  },
  {
    title: 'Your choices',
    text: [
      'Patients: ask your clinic to see, correct or remove your information, or to stop messages. You can also reply STOP to a WhatsApp message.',
      `Doctors and staff: write to ${COMPANY.email} to see, correct or remove your information, or to make a complaint. [Name the grievance contact.]`,
      'Clinics must have the consent of a parent or guardian before recording a child’s information where the law requires it.',
    ],
  },
  {
    title: 'Browser storage',
    text: [
      'We keep your sign-in in this browser tab only, and it ends when you close the tab. We do not use advertising or tracking cookies.',
    ],
  },
  {
    title: 'Changes',
    text: ['If we change this policy we will update this page and its date, and tell clinics about important changes.'],
  },
]

export const TERMS: LegalPart[] = [
  {
    title: 'The agreement',
    text: [
      `These terms are between the clinic that registers and ${OPERATOR}, which operates ${COMPANY.name}. By registering a clinic you accept them and confirm that you are allowed to act for the clinic.`,
    ],
  },
  {
    title: 'What the service does',
    text: [
      `${COMPANY.name} helps clinics manage appointments, the queue, prescriptions, billing and follow-ups. It is a record-keeping tool. It does not give medical advice, and medicine names it suggests are only a typing aid: the doctor is responsible for every prescription and every treatment decision.`,
      'It is not for emergencies. In an emergency, call 112 or go to the nearest hospital.',
    ],
  },
  {
    title: 'What the clinic is responsible for',
    text: [
      'Giving correct details, including the doctor’s registration number.',
      'Keeping passwords private, giving each member of staff their own login, and switching off the login of anyone who leaves.',
      'Having the patient’s consent where it is needed, including for WhatsApp messages, and following the laws and medical council rules that apply to it.',
      'Checking prescriptions, bills and messages before relying on them.',
    ],
  },
  {
    title: 'What is not allowed',
    text: [
      'Using the service for anything unlawful, sending unwanted messages, trying to see another clinic’s records, or disturbing the service for others.',
    ],
  },
  {
    title: 'Price',
    text: ['[State the price, any free period, taxes, and how refunds and cancellations work.] We will tell clinics before any price change.'],
  },
  {
    title: 'Your data',
    text: [
      'The clinic’s records belong to the clinic. We use them only to provide the service, as the privacy policy explains. [State how a clinic gets a copy of its records when it leaves.]',
    ],
  },
  {
    title: 'Availability',
    text: [
      'We work to keep the service running but cannot promise that it will never stop. Internet, WhatsApp and email services outside our control can also fail. Keep a way to see patients when the service is not available.',
    ],
  },
  {
    title: 'Ending the service',
    text: [
      `A clinic can stop at any time by writing to ${COMPANY.email}. We may suspend a clinic that breaks these terms, and will give notice first unless there is a risk to others.`,
    ],
  },
  {
    title: 'Liability and law',
    text: ['[For the lawyer: limits of liability, governing law, and which courts decide disputes.]'],
  },
]
