import { useId } from "react";

/**
 * The brand's paper folds as a repeating pattern that fills its box: a square creased along its
 * halves and diagonals. Drawn as an SVG pattern so its lines take the theme's dot color in light
 * and dark alike; the caller fades it out with a mask.
 */
export function FoldsPattern({ size = 160 }: { size?: number }) {
  // useId gives characters a url(#…) reference does not take, such as colons.
  const id = `folds-${useId().replaceAll(/[^\w-]/g, "")}`;
  const scale = size / 160;
  return (
    <svg aria-hidden className="block size-full">
      <defs>
        <pattern
          id={id}
          width={size}
          height={size}
          patternUnits="userSpaceOnUse"
          patternTransform={scale === 1 ? undefined : `scale(${scale})`}
        >
          <path
            d="M0 0H160M0 0V160M0 80H160M80 0V160M0 0L80 80L160 0M0 160L80 80L160 160"
            fill="none"
            stroke="var(--color-dot)"
            strokeWidth={1.4}
            strokeLinecap="round"
          />
          <path
            d="M40 0V40M120 160V120"
            stroke="var(--color-dot)"
            strokeWidth={1.1}
            strokeLinecap="round"
          />
        </pattern>
      </defs>
      <rect width="100%" height="100%" fill={`url(#${id})`} />
    </svg>
  );
}
