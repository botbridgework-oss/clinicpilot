/** The demo video on /demo. The times are those of the file in public/demo. */
export const DEMO_VIDEO = { src: '/demo/clinisutra-demo.mp4', poster: '/demo/poster.jpg' }

export const DEMO_LENGTH = '4 min 39 sec'

export interface DemoStep {
  /** Where the step starts in the video, in seconds. */
  at: number
  title: string
  text: string
}

/** The parts of the video, with the same instructions in writing. */
export const DEMO_SECTIONS: { title: string; steps: DemoStep[] }[] = [
  {
    title: 'Register and set up',
    steps: [
      { at: 10, title: 'Register your clinic', text: 'Click Register clinic. Enter your details, the code from your email, then the clinic address, fee and timings.' },
      { at: 40.3, title: 'Clinic profile', text: 'Add the doctor’s registration number. A prescription cannot be signed without it.' },
      { at: 49.5, title: 'Working hours', text: 'Set the days, the timings and the minutes for each appointment.' },
      { at: 57.8, title: 'Staff', text: 'Add a receptionist or another doctor. Each person signs in with their own mobile number.' },
    ],
  },
  {
    title: 'Patients and bookings',
    steps: [
      { at: 77.2, title: 'Add a patient', text: 'Open Patients and click Register patient. Tick WhatsApp reminders only if the patient agrees.' },
      { at: 91.7, title: 'Book an appointment', text: 'Choose the patient and pick a free time.' },
      { at: 98.7, title: 'QR code', text: 'Switch it on, print the poster and keep it at reception. Patients scan it and book on their phone.' },
      { at: 134, title: 'Find a doctor', text: 'Patients search by speciality, name or city, and book on the doctor’s own page.' },
    ],
  },
  {
    title: 'See the patient',
    steps: [
      { at: 153.6, title: 'Check in', text: 'Open Queue and click Check in when the patient arrives. They get a token number.' },
      { at: 161.1, title: 'Consultation and prescription', text: 'Start the consultation, enter the diagnosis, and type a few letters to find a medicine.' },
    ],
  },
  {
    title: 'Follow-up',
    steps: [
      { at: 174.7, title: 'Set a follow-up', text: 'On the prescription, choose Yes under Follow-up required. Pick the date and when to remind the patient.' },
      { at: 194, title: 'See who is due', text: 'Patient Recall shows who is upcoming, due today or overdue. Call them, or book a new time.' },
      { at: 220.5, title: 'WhatsApp messages', text: 'What patients receive, and when. Only patients who agreed get messages.' },
      { at: 241, title: 'When they book', text: 'The status changes to Booked by itself and the reminder is not sent.' },
    ],
  },
  {
    title: 'Payment and reports',
    steps: [
      { at: 256.3, title: 'Take payment', text: 'Open Billing, save the bill amount and record the payment.' },
      { at: 263.7, title: 'Reports', text: 'Appointments, follow-ups and money collected, for any dates.' },
    ],
  },
]
