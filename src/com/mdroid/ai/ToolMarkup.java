package com.mdroid.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure parser for tool calls some providers emit as text
 *  markup instead of structured tool_calls (DSML, Anthropic
 *  invoke, Qwen function, JSON tool_call). Converts them to
 *  real calls and strips the markup from the visible text,
 *  so raw markup never leaks into a chat bubble.
 *  Host-testable: no Android / org.json dependency. */
final class ToolMarkup {
    private ToolMarkup() { }

    static final class Call {
        final String name;
        final String argumentsJson;
        Call(String name, String argumentsJson) {
            this.name = name;
            this.argumentsJson = argumentsJson;
        }
    }

    /** Streaming providers may send JSON null for the tool
     *  name in later delta chunks; org.json optString turns
     *  that into the literal text "null", which used to be
     *  appended (run_bashnullnull...). A name piece that is
     *  null/empty/"null" is absent; a name already corrupted
     *  with trailing "null" repeats is repaired. */
    static String cleanToolName(String name) {
        if (name == null) return "";
        String n = name.trim();
        while (n.length() > 4 && n.endsWith("null")) {
            n = n.substring(0, n.length() - 4);
        }
        return "null".equals(n) ? "" : n;
    }

    /** Append one streamed tool-name piece, ignoring absent
     *  pieces so the first real name is never corrupted. */
    static String appendNamePiece(String current, String piece) {
        String cur = current == null ? "" : current;
        if (piece == null) return cur;
        String pc = piece.trim();
        if (pc.isEmpty() || "null".equals(pc)) return cur;
        return cleanToolName(cur + pc);
    }

    static final class Result {
        final String cleanText;
        final List<Call> calls;
        Result(String cleanText, List<Call> calls) {
            this.cleanText = cleanText;
            this.calls = calls;
        }
    }

    // DSML tag: <| DSML | invoke ...>, <｜DSML｜invoke ...>,
    // </| DSML | calls>, also tool_calls wrapper name.
    private static final String DSML_OPEN =
            "<\\s*[|\\uFF5C]\\s*DSML\\s*[|\\uFF5C]\\s*";
    private static final Pattern DSML_INVOKE = Pattern.compile(
            DSML_OPEN + "invoke\\s+name\\s*=\\s*\"([^\"]+)\"\\s*>"
            + "(.*?)"
            + "<\\s*/\\s*[|\\uFF5C]\\s*DSML\\s*[|\\uFF5C]\\s*"
            + "invoke\\s*>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern DSML_PARAM = Pattern.compile(
            DSML_OPEN + "parameter\\s+name\\s*=\\s*\"([^\"]+)\""
            + "(?:\\s+string\\s*=\\s*\"(true|false)\")?\\s*>"
            + "(.*?)"
            + "<\\s*/\\s*[|\\uFF5C]\\s*DSML\\s*[|\\uFF5C]\\s*"
            + "parameter\\s*>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern DSML_ANY = Pattern.compile(
            "<\\s*/?\\s*[|\\uFF5C]\\s*DSML\\s*[|\\uFF5C][^>]*>",
            Pattern.CASE_INSENSITIVE);

    // Anthropic style: <function_calls><invoke name="x">
    // <parameter name="y">v</parameter></invoke></function_calls>
    private static final Pattern XML_INVOKE = Pattern.compile(
            "<invoke\\s+name\\s*=\\s*\"([^\"]+)\"\\s*>(.*?)</invoke>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern XML_PARAM = Pattern.compile(
            "<parameter\\s+name\\s*=\\s*\"([^\"]+)\"\\s*>(.*?)"
            + "</parameter>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    // Qwen style: <function=x><parameter=y>v</parameter></function>
    private static final Pattern QWEN_FN = Pattern.compile(
            "<function\\s*=\\s*([A-Za-z0-9_.-]+)\\s*>(.*?)</function>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern QWEN_PARAM = Pattern.compile(
            "<parameter\\s*=\\s*([A-Za-z0-9_.-]+)\\s*>(.*?)"
            + "</parameter>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    // JSON style: <tool_call>{"name":"x","arguments":{...}}</tool_call>
    // and ```tool_call fenced JSON.
    private static final Pattern JSON_CALL = Pattern.compile(
            "<tool_call>\\s*(\\{.*?\\})\\s*</tool_call>"
            + "|```tool_call\\s*(\\{.*?\\})\\s*```",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /** Visible text only, markup removed. */
    static String clean(String text) {
        return hasMarkup(text) ? parse(text).cleanText
                : text == null ? "" : text;
    }

    static boolean hasMarkup(String text) {
        if (text == null) return false;
        return DSML_ANY.matcher(text).find()
                || XML_INVOKE.matcher(text).find()
                || QWEN_FN.matcher(text).find()
                || JSON_CALL.matcher(text).find()
                || text.contains("<function_calls>");
    }

    /** Parse all markup tool calls; cleanText has every
     *  markup block removed (even incomplete leftovers). */
    static Result parse(String text) {
        if (text == null) {
            return new Result("", new ArrayList<Call>());
        }
        List<Call> calls = new ArrayList<>();
        String work = text;

        work = extractInvokes(work, DSML_INVOKE, DSML_PARAM,
                true, calls);
        work = extractInvokes(work, XML_INVOKE, XML_PARAM,
                false, calls);
        work = extractInvokes(work, QWEN_FN, QWEN_PARAM,
                false, calls);
        work = extractJsonCalls(work, calls);

        // Remove wrapper tags first so text after a complete
        // block survives, then drop a truncated markup block
        // (stream cut mid-invoke) whole: never show it raw.
        work = work.replaceAll("(?is)<\\s*/?\\s*[|\\uFF5C]"
                + "\\s*DSML\\s*[|\\uFF5C]\\s*"
                + "(?:tool_)?calls\\s*>", "");
        work = work.replaceAll(
                "(?is)</?function_calls>", "");
        int cut = indexOfMarkupStart(work);
        if (cut >= 0) work = work.substring(0, cut);
        work = DSML_ANY.matcher(work).replaceAll("");
        String clean = work.replaceAll("\n{3,}", "\n\n").trim();
        return new Result(clean, calls);
    }

    private static int indexOfMarkupStart(String s) {
        Matcher m = Pattern.compile(
                "<\\s*[|\\uFF5C]|<\\s*invoke\\b"
                + "|<\\s*function\\s*=|<\\s*tool_call>",
                Pattern.CASE_INSENSITIVE).matcher(s);
        return m.find() ? m.start() : -1;
    }

    private static String extractInvokes(String work,
            Pattern invokePat, Pattern paramPat,
            boolean dsml, List<Call> calls) {
        Matcher m = invokePat.matcher(work);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String name = m.group(1).trim();
            String body = m.group(2);
            StringBuilder args = new StringBuilder("{");
            Matcher p = paramPat.matcher(body);
            boolean first = true;
            while (p.find()) {
                String key = p.group(1).trim();
                String value;
                boolean forceString;
                if (dsml) {
                    forceString = "true".equalsIgnoreCase(
                            p.group(2));
                    value = p.group(3);
                } else {
                    forceString = false;
                    value = p.group(2);
                }
                if (!first) args.append(',');
                first = false;
                args.append(jsonString(key)).append(':')
                        .append(jsonValue(value, forceString));
            }
            args.append('}');
            if (!name.isEmpty()) {
                calls.add(new Call(name, args.toString()));
            }
            m.appendReplacement(sb, "");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String extractJsonCalls(String work,
            List<Call> calls) {
        Matcher m = JSON_CALL.matcher(work);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String json = m.group(1) != null
                    ? m.group(1) : m.group(2);
            Call c = callFromJson(json);
            if (c != null) calls.add(c);
            m.appendReplacement(sb, "");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** {"name":"x","arguments":{...}} / "parameters" /
     *  "input", arguments may itself be a JSON string. */
    static Call callFromJson(String json) {
        if (json == null) return null;
        String name = jsonStringField(json, "name");
        if (name == null || name.isEmpty()) return null;
        String args = null;
        for (String key : new String[] {"arguments",
                "parameters", "input", "args"}) {
            args = jsonRawField(json, key);
            if (args != null) break;
        }
        if (args == null) args = "{}";
        args = args.trim();
        if (args.startsWith("\"")) {
            String un = unquote(args);
            args = un != null && un.trim().startsWith("{")
                    ? un.trim() : "{}";
        }
        if (!args.startsWith("{")) args = "{}";
        return new Call(name, args);
    }

    private static String jsonStringField(String json,
            String key) {
        Matcher m = Pattern.compile(
                "\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                .matcher(json);
        return m.find() ? unescape(m.group(1)) : null;
    }

    /** Raw JSON value for a top-level-ish key: balanced
     *  object/array, quoted string, or bare literal. */
    private static String jsonRawField(String json,
            String key) {
        Matcher m = Pattern.compile(
                "\"" + key + "\"\\s*:\\s*").matcher(json);
        if (!m.find()) return null;
        int i = m.end();
        if (i >= json.length()) return null;
        char c = json.charAt(i);
        if (c == '{' || c == '[') {
            int depth = 0;
            boolean inStr = false;
            for (int j = i; j < json.length(); j++) {
                char ch = json.charAt(j);
                if (inStr) {
                    if (ch == '\\') j++;
                    else if (ch == '"') inStr = false;
                } else if (ch == '"') {
                    inStr = true;
                } else if (ch == '{' || ch == '[') {
                    depth++;
                } else if (ch == '}' || ch == ']') {
                    if (--depth == 0) {
                        return json.substring(i, j + 1);
                    }
                }
            }
            return null;
        }
        if (c == '"') {
            for (int j = i + 1; j < json.length(); j++) {
                char ch = json.charAt(j);
                if (ch == '\\') j++;
                else if (ch == '"') {
                    return json.substring(i, j + 1);
                }
            }
            return null;
        }
        int j = i;
        while (j < json.length()
                && ",}] \t\r\n".indexOf(json.charAt(j)) < 0) {
            j++;
        }
        return json.substring(i, j);
    }

    /** Typed value: string="true" (or plain text) stays a
     *  JSON string; numbers/booleans/null/objects/arrays
     *  pass through as JSON when not forced. */
    static String jsonValue(String raw, boolean forceString) {
        String v = raw == null ? "" : raw;
        if (!forceString) {
            String t = v.trim();
            if (t.equals("true") || t.equals("false")
                    || t.equals("null")
                    || t.matches("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?")
                    || (t.startsWith("{") && t.endsWith("}"))
                    || (t.startsWith("[") && t.endsWith("]"))) {
                return t;
            }
        }
        return jsonString(v);
    }

    static String jsonString(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(
                                "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    private static String unquote(String quoted) {
        if (quoted.length() < 2) return null;
        return unescape(quoted.substring(1,
                quoted.length() - 1));
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 < s.length()) {
                            try {
                                sb.append((char) Integer.parseInt(
                                        s.substring(i + 1, i + 5),
                                        16));
                                i += 4;
                            } catch (Exception e) {
                                sb.append('u');
                            }
                        } else {
                            sb.append('u');
                        }
                        break;
                    default: sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
