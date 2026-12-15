import { authHeader, type SnippetAuth } from "@/features/endpoints/request-snippet";

import type { StreamSummary } from "./api";

export type SnippetFormat = "shell" | "javascript" | "python";
export const SNIPPET_FORMATS: readonly SnippetFormat[] = ["shell", "javascript", "python"];

/** The command-line tool each channel is tried with. */
export const SHELL_TOOL = { SSE: "curl", WEBSOCKET: "websocat" } as const;

/**
 * Code that connects to a stream and prints each event, in the format asked for. Credentials go
 * as a header with a placeholder, except in JavaScript: a browser's EventSource and WebSocket
 * cannot send headers, so they go in the URL.
 */
export function streamSnippet(
  stream: Pick<StreamSummary, "channel">,
  url: string,
  format: SnippetFormat,
  auth: SnippetAuth | undefined,
): string {
  const header = authHeader(auth);
  const browserUrl = header
    ? `${url}${url.includes("?") ? "&" : "?"}access_token=${header[1].replace(/^(Bearer|Basic) /, "")}`
    : url;
  if (stream.channel === "SSE") {
    switch (format) {
      case "shell":
        return [
          `curl -N ${url} \\`,
          ...(header ? [`  -H "${header[0]}: ${header[1]}" \\`] : []),
          `  -H "Accept: text/event-stream"`,
        ].join("\n");
      case "javascript":
        return [
          `const source = new EventSource("${browserUrl}");`,
          ``,
          `source.onmessage = (message) => {`,
          `  console.log(JSON.parse(message.data));`,
          `};`,
        ].join("\n");
      default:
        return [
          `import json`,
          `import requests`,
          ``,
          `with requests.get(`,
          `    "${url}",`,
          ...(header ? [`    headers={"${header[0]}": "${header[1]}"},`] : []),
          `    stream=True,`,
          `) as response:`,
          `    for line in response.iter_lines(decode_unicode=True):`,
          `        if line.startswith("data: "):`,
          `            print(json.loads(line[6:]))`,
        ].join("\n");
    }
  }
  switch (format) {
    case "shell":
      return header ? `websocat -H="${header[0]}: ${header[1]}" ${url}` : `websocat ${url}`;
    case "javascript":
      return [
        `const socket = new WebSocket("${browserUrl}");`,
        ``,
        `socket.onmessage = (message) => {`,
        `  console.log(JSON.parse(message.data));`,
        `};`,
      ].join("\n");
    default:
      return [
        `import asyncio`,
        `import json`,
        `import websockets`,
        ``,
        `async def main():`,
        `    async with websockets.connect(`,
        `        "${url}",`,
        ...(header ? [`        additional_headers={"${header[0]}": "${header[1]}"},`] : []),
        `    ) as socket:`,
        `        async for message in socket:`,
        `            print(json.loads(message))`,
        ``,
        `asyncio.run(main())`,
      ].join("\n");
  }
}
