import { initials } from '@/lib/navigation'
import { TONES, toneFor } from '@/lib/tones'
import { cn } from '@/lib/utils'

/** A person's initials in their own colour. Decoration: the name is always written beside it. */
export function Avatar({ name, className }: { name: string; className?: string }) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        'flex size-9 shrink-0 items-center justify-center rounded-full text-xs font-semibold',
        TONES[toneFor(name)].soft,
        className,
      )}
    >
      {initials(name)}
    </span>
  )
}
