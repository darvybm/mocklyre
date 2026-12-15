import { cn } from "@/lib/cn";

/** The space some code will take, while the editor that shows it loads: nothing moves after. */
export function CodeSpace({
  value,
  minHeight = "0rem",
  maxHeight,
  className,
}: {
  value: string;
  minHeight?: string;
  maxHeight: string;
  className?: string;
}) {
  // Lines are 1.5rem tall, with 12px above the first and below the last.
  const lines = value.split("\n").length;
  return (
    <div
      className={cn("min-w-0 flex-1", className)}
      style={{ height: `clamp(${minHeight}, ${lines * 1.5 + 1.5}rem, ${maxHeight})` }}
    />
  );
}
