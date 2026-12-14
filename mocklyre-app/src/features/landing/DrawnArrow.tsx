import { Bird } from "@/components/brand/Bird";
import { cn } from "@/lib/cn";

/**
 * The brand stroke under the headline: three dots, then a line that turns down into an arrow,
 * echoing the logo. The dots pop in and the line draws itself once, on load. The view box is cropped
 * to the drawing, so its edges line up with whatever it is placed under.
 */
export function DrawnArrow({ className }: { className?: string }) {
  return (
    <svg
      viewBox="2.4 0 307.3 56"
      fill="none"
      aria-hidden
      className={cn("overflow-visible text-brand", className)}
    >
      {[6, 20, 34].map((cx, index) => (
        <circle
          key={cx}
          cx={cx}
          cy={12}
          r={3.6}
          fill="currentColor"
          className="animate-pop-in"
          style={{ animationDelay: `${200 + index * 90}ms`, transformOrigin: `${cx}px 12px` }}
        />
      ))}
      <path
        d="M48 12H284a14 14 0 0 1 14 14v18"
        pathLength={1}
        stroke="currentColor"
        strokeWidth={5.4}
        strokeLinecap="round"
        strokeLinejoin="round"
        strokeDasharray="1"
        className="animate-draw"
        style={{ animationDelay: "480ms" }}
      />
      <path
        d="M289 37l9 9 9-9"
        pathLength={1}
        stroke="currentColor"
        strokeWidth={5.4}
        strokeLinecap="round"
        strokeLinejoin="round"
        strokeDasharray="1"
        className="animate-draw"
        style={{ animationDelay: "1350ms", animationDuration: "350ms" }}
      />
    </svg>
  );
}

/**
 * Large, faint version of the brand stroke, the hero's background. It starts at the bottom left
 * with the three dots, then a dotted trail rises under the buttons and lands on the origami bird.
 * Trail and bird share the faint color, the eye included, so the whole reads as background.
 *
 * Its coordinates are the hero content box in pixels. The bird sits under the buttons, partly in
 * the gap before the preview: on narrower screens the preview's edge may cover a little of it,
 * which is accepted to keep it large and above the fold. It only shows in the two-column layout.
 */
export function BackgroundStroke() {
  return (
    <svg
      width="1200"
      height="728"
      viewBox="0 0 1200 728"
      fill="none"
      aria-hidden
      className="pointer-events-none absolute top-0 left-0 hidden overflow-visible text-stroke-faint lg:block"
    >
      {/* Raised as a whole so it starts close under the buttons, without an empty band. */}
      <g transform="translate(0 -56)">
        <g fill="currentColor">
          <circle cx="38" cy="690" r="8" />
          <circle cx="70" cy="676" r="8" />
          <circle cx="102" cy="662" r="8" />
        </g>
        {/*
        A dash of almost no length with round caps draws a round dot; the gap sets their spacing.
        The trail fades in rather than drawing itself: dashes cannot also carry the draw animation.
      */}
        <path
          d="M134 648C230 612 300 690 380 672C420 662 448 652 470 640"
          stroke="currentColor"
          strokeWidth={16}
          strokeLinecap="round"
          strokeDasharray="0.1 34"
          className="animate-fade-in"
          style={{ animationDuration: "900ms", animationDelay: "300ms", animationFillMode: "both" }}
        />
        <g
          className="animate-fade-in"
          style={{ animationDuration: "900ms", animationDelay: "900ms", animationFillMode: "both" }}
        >
          <Bird x={440} y={436} width={205} rotate={-10} eye="currentColor" />
        </g>
      </g>
    </svg>
  );
}
