/** The event that asks the portal's search to open, for buttons outside the header. */
const OPEN_SEARCH = "docs:open-search";

export function openDocsSearch() {
  window.dispatchEvent(new Event(OPEN_SEARCH));
}

export function onOpenDocsSearch(listener: () => void) {
  window.addEventListener(OPEN_SEARCH, listener);
  return () => window.removeEventListener(OPEN_SEARCH, listener);
}
