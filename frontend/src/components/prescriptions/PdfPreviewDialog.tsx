import { Download, Printer } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'

import { Alert } from '@/components/StateViews'
import { Button, buttonVariants } from '@/components/ui/button'
import { Dialog } from '@/components/ui/dialog'
import { Skeleton } from '@/components/ui/skeleton'
import { errorMessage } from '@/services/http'
import { fetchPrescriptionPdfUrl } from '@/services/prescriptions'

interface PdfPreviewDialogProps {
  prescriptionId: string
  /** Used as the name of the downloaded file. */
  fileName: string
  /** True while the prescription is unsigned; the PDF is then marked as not valid. */
  draft: boolean
  onClose: () => void
}

/**
 * Shows the prescription PDF exactly as it will print, with Print and
 * Download. The PDF is fetched with the user's access token and held only
 * while this dialog is open.
 */
export function PdfPreviewDialog({ prescriptionId, fileName, draft, onClose }: PdfPreviewDialogProps) {
  const frameRef = useRef<HTMLIFrameElement>(null)
  const [url, setUrl] = useState<string | null>(null)
  const [problem, setProblem] = useState<string | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    let created: string | null = null
    setUrl(null)
    setProblem(null)
    fetchPrescriptionPdfUrl(prescriptionId, controller.signal)
      .then((objectUrl) => {
        created = objectUrl
        if (controller.signal.aborted) {
          URL.revokeObjectURL(objectUrl)
        } else {
          setUrl(objectUrl)
        }
      })
      .catch((error) => {
        if (!controller.signal.aborted) setProblem(errorMessage(error))
      })
    return () => {
      controller.abort()
      if (created) URL.revokeObjectURL(created)
    }
  }, [prescriptionId, attempt])

  function print() {
    const frame = frameRef.current?.contentWindow
    if (frame) {
      frame.focus()
      frame.print()
    }
  }

  return (
    <Dialog
      title={draft ? 'Prescription preview (draft, not valid)' : 'Prescription'}
      size="lg"
      tall
      onClose={onClose}
      headerActions={
        <>
          <Button variant="outline" size="sm" disabled={!url} onClick={print}>
            <Printer aria-hidden="true" />
            Print
          </Button>
          {url ? (
            <a href={url} download={fileName} className={buttonVariants({ variant: 'outline', size: 'sm' })}>
              <Download aria-hidden="true" />
              Download
            </a>
          ) : null}
        </>
      }
    >
      {problem ? (
        <div className="p-3">
          <Alert title="The PDF could not be loaded">
            {problem}{' '}
            <button type="button" className="font-medium underline" onClick={() => setAttempt((n) => n + 1)}>
              Try again
            </button>
          </Alert>
        </div>
      ) : url ? (
        <iframe ref={frameRef} src={url} title="Prescription PDF" className="h-full min-h-[70dvh] w-full rounded bg-card" />
      ) : (
        <div role="status" aria-label="Loading PDF" className="h-full min-h-[70dvh]">
          <Skeleton className="h-full min-h-[70dvh] w-full" />
        </div>
      )}
    </Dialog>
  )
}
