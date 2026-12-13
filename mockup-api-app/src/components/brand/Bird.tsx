import type { CSSProperties } from "react";

import BirdSvg from "@/assets/illustrations/bird.svg?react";

/** Height to width of the drawing, from its view box (2154 × 2003). */
const RATIO = 2003 / 2154;

interface BirdProps {
  /** Where its box starts, in the user units of the SVG it is drawn in. */
  x: number;
  y: number;
  width: number;
  /** Degrees, around the center of the bird. */
  rotate?: number;
  /** Classes for the bird; its lines take the text color (`text-*`). */
  className?: string;
  /**
   * The eye's color, any CSS color. It is the brand accent by default, the one touch of color of
   * every illustration; "currentColor" makes it as faint as the lines in decorative uses, and on
   * an orange background it takes a light color, where the accent would not show.
   */
  eye?: string;
}

/**
 * The Mocklyre mascot, an origami lyrebird, for use inside an SVG: decorative paths end in it.
 * Meant for sizes of about 64 px and up; below that its folds blur, and the isotype is used
 * instead.
 */
export function Bird({
  x,
  y,
  width,
  rotate = 0,
  className,
  eye = "var(--color-brand)",
}: BirdProps) {
  const height = width * RATIO;
  // Typed rather than asserted: React's style type does not list custom properties.
  const style: CSSProperties & Record<"--bird-eye", string> = { "--bird-eye": eye };
  return (
    <g transform={`rotate(${rotate} ${x + width / 2} ${y + height / 2})`}>
      <BirdSvg
        x={x}
        y={y}
        width={width}
        height={height}
        aria-hidden
        // The eye is the drawing's last path, the only one with a fill of its own.
        className={`[&>path:last-child]:fill-(--bird-eye) ${className ?? ""}`}
        style={style}
      />
    </g>
  );
}
