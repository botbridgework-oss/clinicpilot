import { cn } from '@/lib/utils'

/** One heartbeat, 160 wide, entering and leaving at half height. */
export const BEAT = 'M0 32h36l8-10 8 10h12l8 12 12-40 12 54 10-26h10l8-8 8 8h28'

/** Decoration: the Clinisutra heartbeat in a line across its container. */
export function HeartbeatLine({ className }: { className?: string }) {
  return (
    <div aria-hidden="true" className={cn('flex items-center text-[#5fd4bf]', className)}>
      <span className="h-0.5 flex-1 bg-current" />
      <svg viewBox="0 0 160 64" className="h-16 w-40 shrink-0" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round">
        <path d={BEAT} />
      </svg>
      <span className="h-0.5 flex-1 bg-current" />
    </div>
  )
}
