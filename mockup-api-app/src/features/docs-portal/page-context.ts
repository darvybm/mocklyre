import { createContext } from "react";

/** What the page being read says about itself, for parts of it the MDX does not write. */
export const DocsPageContext = createContext<{
  description?: string;
  /** The connector the page documents, by kind, for its logo beside the title. */
  connector?: string;
}>({});
