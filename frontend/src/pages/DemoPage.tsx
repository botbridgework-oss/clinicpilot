import { ArrowRight, Play } from 'lucide-react'
import { useRef } from 'react'
import { Link } from 'react-router'

import { SiteHero } from '@/components/site/SiteHero'
import { buttonVariants } from '@/components/ui/button'
import { DEMO_LENGTH, DEMO_SECTIONS, DEMO_VIDEO } from '@/lib/demo'
import { cn } from '@/lib/utils'

function clock(seconds: number): string {
  return `${Math.floor(seconds / 60)}:${String(Math.floor(seconds % 60)).padStart(2, '0')}`
}

/** /demo: a video of the whole product, from registration to reports, with the same steps in writing. */
export function DemoPage() {
  const video = useRef<HTMLVideoElement>(null)

  function playFrom(seconds: number) {
    const player = video.current
    if (!player) return
    player.currentTime = seconds
    player.scrollIntoView({ block: 'center' })
    // Refused only if the visitor's browser blocks it; the play button still works.
    void player.play()?.catch(() => undefined)
  }

  return (
    <main className="flex-1">
      <div className="bg-linear-to-b from-brand-deep from-60% to-card to-60%">
        <SiteHero
          title={
            <>
              See how it <em>works</em>
            </>
          }
          text={`From registering your clinic to follow-ups and reports. ${DEMO_LENGTH}, with sound.`}
        />
        <div className="mx-auto max-w-5xl px-4 sm:px-8">
          <video
            ref={video}
            controls
            playsInline
            preload="metadata"
            poster={DEMO_VIDEO.poster}
            width={1600}
            height={900}
            aria-label="Clinisutra demo video"
            className="aspect-video h-auto w-full rounded-2xl bg-brand-deep shadow-xl"
          >
            <source src={DEMO_VIDEO.src} type="video/mp4" />
            <a href={DEMO_VIDEO.src}>Download the demo video</a>
          </video>
          <p className="mt-3 text-center text-sm text-muted-foreground">
            The clinic, patients and numbers in the video are made up.
          </p>
        </div>
      </div>

      <section aria-labelledby="demo-steps" className="mx-auto max-w-5xl px-4 py-14 sm:px-8 sm:py-16">
        <h2 id="demo-steps" className="text-3xl font-bold tracking-tight text-balance">
          The steps in the video
        </h2>
        <p className="mt-2 text-muted-foreground">Choose a step to play the video from there.</p>
        {DEMO_SECTIONS.map(({ title: section, steps }) => (
          <div key={section} className="mt-10">
            <h3 className="text-xl font-semibold">{section}</h3>
            <ol className="mt-4 grid gap-4 sm:grid-cols-2">
              {steps.map(({ at, title, text }) => (
                <li key={title}>
                  <button
                    type="button"
                    onClick={() => playFrom(at)}
                    className="group flex h-full w-full items-start gap-4 rounded-xl border border-border bg-card p-4 text-left transition-shadow hover:shadow-md"
                  >
                    <span
                      aria-hidden="true"
                      className="flex size-10 shrink-0 items-center justify-center rounded-full bg-primary-soft text-primary group-hover:bg-primary group-hover:text-white"
                    >
                      <Play className="size-4" />
                    </span>
                    <span>
                      <span className="block font-semibold">
                        {title} <span className="ml-1 text-sm font-normal tabular-nums text-muted-foreground">{clock(at)}</span>
                      </span>
                      <span className="mt-0.5 block text-sm leading-relaxed text-muted-foreground">{text}</span>
                    </span>
                  </button>
                </li>
              ))}
            </ol>
          </div>
        ))}
        <Link to="/register-clinic" className={cn(buttonVariants({ size: 'lg' }), 'mt-10')}>
          Register your clinic
          <ArrowRight aria-hidden="true" />
        </Link>
      </section>
    </main>
  )
}
