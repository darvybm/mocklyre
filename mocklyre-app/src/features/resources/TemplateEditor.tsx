import { lazy, Suspense, type ComponentProps } from "react";

import { CodeSpace } from "@/features/endpoints/editor/CodeSpace";

import type * as CodeMirror from "./template-code-mirror";

export type { TemplateCompletion } from "./template-code-mirror";

const Editor = lazy(() =>
  import("./template-code-mirror").then((code) => ({ default: code.TemplateEditor })),
);

/** The object template in a code editor, loaded the first time one is shown. */
export function TemplateEditor(props: ComponentProps<typeof CodeMirror.TemplateEditor>) {
  return (
    <Suspense
      fallback={
        <CodeSpace
          value={props.value}
          minHeight="20rem"
          maxHeight="40rem"
          className="rounded-2xl bg-surface shadow-card"
        />
      }
    >
      <Editor {...props} />
    </Suspense>
  );
}
