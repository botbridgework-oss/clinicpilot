import { Select } from '@/components/ui/input'
import type { Doctor } from '@/services/appointments'

interface DoctorFilterProps {
  doctors: Doctor[] | undefined
  /** Empty string means all doctors. */
  value: string
  onChange: (doctorId: string) => void
  className?: string
}

export function DoctorFilter({ doctors, value, onChange, className }: DoctorFilterProps) {
  return (
    <Select
      aria-label="Doctor"
      className={className}
      value={value}
      onChange={(event) => onChange(event.target.value)}
    >
      <option value="">All doctors</option>
      {doctors?.map((doctor) => (
        <option key={doctor.id} value={doctor.id}>
          {doctor.fullName}
        </option>
      ))}
    </Select>
  )
}
