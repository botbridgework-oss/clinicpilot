import { X } from 'lucide-react'
import { useEffect, useId, useRef, type ReactNode, type RefObject } from 'react'

import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

const SIZES = {
  sm: 'max-w-md',
  md: 'max-w-lg',
  lg: 'max-w-4xl',
} as const

interface DialogProps {
  title: string
  /** A line under the title: who or what the dialog is about. */
  description?: ReactNode
  onClose: () => void
  size?: keyof typeof SIZES
  /** `alertdialog` for a confirmation that interrupts the user. */
  role?: 'dialog' | 'alertdialog'
  /** Fill the height of the screen (the PDF preview). */
  tall?: boolean
  /** Extra controls in the header, before the close button. */
  headerActions?: ReactNode
  /** Buttons pinned to the bottom. */
  footer?: ReactNode
  /** Focused when the dialog opens; otherwise the first control in the body. */
  initialFocus?: RefObject<HTMLElement | null>
  /** When false, Escape and clicking outside do nothing (a request is in flight). */
  dismissable?: boolean
  children?: ReactNode
}

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), iframe, [tabindex]:not([tabindex="-1"])'

/**
 * The one dialog used across the app, so every dialog behaves the same:
 * a sheet from the bottom on phones and a centred panel on larger screens;
 * Escape or a click outside closes it; focus moves in, stays in while it is
 * open, and returns to where it was; the page behind does not scroll.
 */
export function Dialog({
  title,
  description,
  onClose,
  size = 'sm',
  role = 'dialog',
  tall,
  headerActions,
  footer,
  initialFocus,
  dismissable = true,
  children,
}: DialogProps) {
  const titleId = useId()
  const panelRef = useRef<HTMLDivElement>(null)
  const bodyRef = useRef<HTMLDivElement>(null)
  const onCloseRef = useRef(onClose)
  onCloseRef.current = onClose
  const dismissableRef = useRef(dismissable)
  dismissableRef.current = dismissable

  useEffect(() => {
    const previouslyFocused = document.activeElement as HTMLElement | null
    const target =
      initialFocus?.current ??
      bodyRef.current?.querySelector<HTMLElement>(FOCUSABLE) ??
      panelRef.current?.querySelector<HTMLElement>(FOCUSABLE)
    target?.focus()

    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'

    function onKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape' && dismissableRef.current) {
        event.stopPropagation()
        onCloseRef.current()
        return
      }
      if (event.key !== 'Tab' || !panelRef.current) return
      const focusable = Array.from(panelRef.current.querySelectorAll<HTMLElement>(FOCUSABLE))
      if (focusable.length === 0) return
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('keydown', onKeyDown)
      document.body.style.overflow = previousOverflow
      previouslyFocused?.focus?.()
    }
    // Runs once per open; the refs carry the latest callbacks.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  return (
    <div
      className={cn(
        'fixed inset-0 z-50 flex justify-center bg-foreground/40',
        tall ? 'items-stretch sm:p-4' : 'items-end sm:items-center sm:p-4',
      )}
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && dismissable) onClose()
      }}
    >
      <div
        ref={panelRef}
        role={role}
        aria-modal="true"
        aria-labelledby={titleId}
        className={cn(
          'flex w-full flex-col bg-card shadow-xl sm:rounded-xl',
          SIZES[size],
          tall ? 'h-full' : 'max-h-[90dvh] rounded-t-xl',
        )}
      >
        <div className="flex items-start justify-between gap-3 border-b border-border px-5 py-4">
          <div className="min-w-0">
            <h2 id={titleId} className="text-lg font-semibold">
              {title}
            </h2>
            {description && <div className="mt-0.5 text-sm text-muted-foreground">{description}</div>}
          </div>
          <div className="flex shrink-0 items-center gap-2">
            {headerActions}
            {role === 'dialog' && (
              <Button variant="ghost" size="icon" aria-label={`Close ${title.toLowerCase()}`} onClick={onClose}>
                <X aria-hidden="true" />
              </Button>
            )}
          </div>
        </div>
        {children !== undefined && children !== null && (
          <div ref={bodyRef} className={cn('min-h-0 flex-1 overflow-y-auto', tall ? 'bg-muted p-2 sm:p-3' : 'px-5 py-4')}>
            {children}
          </div>
        )}
        {footer && (
          <div className="flex flex-col-reverse gap-2 border-t border-border px-5 py-4 sm:flex-row sm:justify-end">
            {footer}
          </div>
        )}
      </div>
    </div>
  )
}

interface ConfirmDialogProps {
  title: string
  body: ReactNode
  confirmLabel: string
  cancelLabel: string
  /** Style the confirm button as a destructive action. */
  destructive?: boolean
  busy?: boolean
  onConfirm: () => void
  onCancel: () => void
}

/** A yes/no question before something that cannot be undone. */
export function ConfirmDialog({
  title,
  body,
  confirmLabel,
  cancelLabel,
  destructive,
  busy,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  return (
    <Dialog
      title={title}
      description={body}
      role="alertdialog"
      onClose={onCancel}
      dismissable={!busy}
      footer={
        <>
          <Button variant="outline" onClick={onCancel} disabled={busy}>
            {cancelLabel}
          </Button>
          <Button variant={destructive ? 'destructive' : 'default'} onClick={onConfirm} disabled={busy}>
            {confirmLabel}
          </Button>
        </>
      }
    />
  )
}
