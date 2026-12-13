package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.portability.ImportedPieces.Response;
import com.darvybm.mocklyre.webhook.WebhookJson;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * One or more cURL commands as a Mocklyre document: each becomes a p-endpoint for its method and
 * path that answers 200 with the body given, such as the real response pasted, or {} without one.
 */
@Component
@RequiredArgsConstructor
public class CurlImport {

  private static final Pattern CURL = Pattern.compile("(?is)^\\s*(?:\\$\\s*)?curl(?:\\.exe)?\\s.*");

  /** Options that take a value, which is not the URL. */
  private static final Set<String> WITH_VALUE =
      Set.of(
          "-H",
          "--header",
          "-u",
          "--user",
          "-A",
          "--user-agent",
          "-e",
          "--referer",
          "-b",
          "--cookie",
          "-c",
          "--cookie-jar",
          "-o",
          "--output",
          "-m",
          "--max-time",
          "--connect-timeout",
          "-x",
          "--proxy",
          "-w",
          "--write-out",
          "--retry",
          "-T",
          "--upload-file",
          "--cert",
          "-E",
          "--key",
          "--cacert",
          "--resolve",
          "-r",
          "--range",
          "--limit-rate",
          "--max-redirs",
          "-K",
          "--config",
          "--oauth2-bearer");

  /** Options that send a body, and so make the method POST unless one is given. */
  private static final Set<String> DATA =
      Set.of(
          "-d",
          "--data",
          "--data-raw",
          "--data-binary",
          "--data-urlencode",
          "--data-ascii",
          "--json",
          "-F",
          "--form",
          "--form-string");

  private final JsonMapper mapper;
  private final WebhookJson printer;

  /** Whether the text is a cURL command rather than a document. */
  public static boolean isCurl(String content) {
    return CURL.matcher(content).matches();
  }

  /** The commands as endpoints; {@code response} is the body each answers, or {} when empty. */
  public Translated translate(String content, @Nullable String response) {
    ImportedPieces pieces = new ImportedPieces(mapper, printer);
    String body = response == null ? "" : response.strip();
    String contentType;
    if (body.isEmpty()) {
      body = "{}";
      contentType = ImportedPieces.JSON;
    } else if (pieces.isJson(body)) {
      body = printer.pretty(mapper.readTree(body));
      contentType = ImportedPieces.JSON;
    } else {
      contentType = "text/plain";
    }
    String host = null;
    for (List<String> command : commands(content)) {
      Command parsed = parse(command);
      if (parsed == null) {
        continue;
      }
      host = host == null ? parsed.host() : host;
      String path = ImportedPieces.template(parsed.path());
      pieces.endpoint(
          parsed.method() + " " + path,
          null,
          parsed.method(),
          path,
          null,
          List.of(new Response("OK", 200, contentType, body, null)));
    }
    return new Translated(pieces.document(host == null ? "cURL" : host, null), pieces.warnings());
  }

  public record Command(String method, String host, String path) {}

  /** A command's method and URL; null when it has no URL. */
  public static @Nullable Command parse(List<String> words) {
    String method = null;
    boolean data = false;
    boolean get = false;
    String url = null;
    for (int i = 1; i < words.size(); i++) {
      String word = words.get(i);
      if (word.equals("-X") || word.equals("--request")) {
        method = i + 1 < words.size() ? words.get(++i) : method;
      } else if (word.startsWith("-X") && word.length() > 2 && !word.startsWith("--")) {
        method = word.substring(2);
      } else if (word.startsWith("--request=")) {
        method = word.substring("--request=".length());
      } else if (word.equals("--url")) {
        url = i + 1 < words.size() ? words.get(++i) : url;
      } else if (word.equals("-G") || word.equals("--get")) {
        get = true;
      } else if (word.equals("-I") || word.equals("--head")) {
        method = "HEAD";
      } else if (DATA.contains(word)) {
        data = true;
        i++;
      } else if (WITH_VALUE.contains(word)) {
        i++;
      } else if (!word.startsWith("-") && url == null) {
        url = word;
      }
    }
    if (url == null) {
      return null;
    }
    String verb = method != null ? method : get ? "GET" : data ? "POST" : "GET";
    String address = url.matches("(?i)^[a-z][a-z0-9+.-]*://.*") ? url : "http://" + url;
    String rest = address.replaceFirst("^[^:]+://", "");
    int slash = rest.indexOf('/');
    String authority = slash < 0 ? rest : rest.substring(0, slash);
    String host = authority.replaceFirst("^.*@", "").replaceFirst(":\\d+$", "");
    String path = slash < 0 ? "/" : decoded(rest.substring(slash).replaceAll("[?#].*$", ""));
    return new Command(verb.toUpperCase(Locale.ROOT), host, path);
  }

  private static String decoded(String path) {
    try {
      return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return path;
    }
  }

  /**
   * The words of each command, as a shell splits them: quotes kept together, line continuations
   * ("\", or "^" from Windows) joined, a new line starting a new command.
   */
  public static List<List<String>> commands(String content) {
    String text = content.replaceAll("[\\\\^]\\r?\\n", " ");
    List<List<String>> commands = new ArrayList<>();
    List<String> words = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    boolean inWord = false;
    char quote = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quote == '\'') {
        if (c == '\'') {
          quote = 0;
        } else {
          word.append(c);
        }
      } else if (quote == '"') {
        if (c == '\\' && i + 1 < text.length() && "\"\\$`".indexOf(text.charAt(i + 1)) >= 0) {
          word.append(text.charAt(++i));
        } else if (c == '"') {
          quote = 0;
        } else {
          word.append(c);
        }
      } else if (c == '\'' || c == '"') {
        quote = c;
        inWord = true;
      } else if (c == '\\' && i + 1 < text.length()) {
        word.append(text.charAt(++i));
        inWord = true;
      } else if (Character.isWhitespace(c)) {
        if (inWord) {
          words.add(word.toString());
          word.setLength(0);
          inWord = false;
        }
        if (c == '\n' && !words.isEmpty()) {
          commands.add(words);
          words = new ArrayList<>();
        }
      } else {
        word.append(c);
        inWord = true;
      }
    }
    if (inWord) {
      words.add(word.toString());
    }
    if (!words.isEmpty()) {
      commands.add(words);
    }
    return commands.stream()
        .map(command ->
            command.isEmpty() || !command.getFirst().startsWith("$")
                ? command
                : command.subList(1, command.size()))
        .filter(command ->
            !command.isEmpty()
                && command.getFirst().toLowerCase(Locale.ROOT).matches("curl(\\.exe)?"))
        .toList();
  }
}
