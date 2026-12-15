import { lazy, Suspense, type ComponentProps } from "react";

import type * as CodeMirror from "./code-mirror";
import { CodeSpace } from "./CodeSpace";

export type { Variable } from "./code-mirror";

// The editor is the heaviest part of the console: it loads the first time a page shows code.
const Viewer = lazy(() => import("./code-mirror").then((code) => ({ default: code.CodeViewer })));
const Editor = lazy(() => import("./code-mirror").then((code) => ({ default: code.CodeEditor })));

/** Read-only code: line numbers, folding and highlighting. */
export function CodeViewer(props: ComponentProps<typeof CodeMirror.CodeViewer>) {
  const { value, fill, frameless, maxHeight = "32rem" } = props;
  return (
    <Suspense
      fallback={
        fill ? (
          <div className="min-h-0 min-w-0 flex-1" />
        ) : (
          <CodeSpace
            value={value}
            maxHeight={maxHeight}
            className={frameless ? "" : "rounded-xl border border-line"}
          />
        )
      }
    >
      <Viewer {...props} />
    </Suspense>
  );
}

/** A code editor for response bodies, with template variables. */
export function CodeEditor(props: ComponentProps<typeof CodeMirror.CodeEditor>) {
  return (
    <Suspense fallback={<CodeSpace value={props.value} minHeight="16rem" maxHeight="36rem" />}>
      <Editor {...props} />
    </Suspense>
  );
}
