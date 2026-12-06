package com.coinfolio.portfolio.data;

/** Small bounded JSON grammar check; values are still parsed by Android org.json. */
public final class JsonSyntax {
    private final String text;
    private int at;
    public JsonSyntax(String text) { this.text = text; }
    public void validate() { space(); value(0); space(); if (at != text.length()) invalid(); }
    private void value(int depth) {
        if (depth > 32 || at >= text.length()) invalid();
        char c = text.charAt(at);
        if (c == '{') {
            at++; space(); if (take('}')) return;
            while (true) {
                string(); space(); expect(':'); space(); value(depth + 1); space();
                if (take('}')) return; expect(','); space();
            }
        } else if (c == '[') {
            at++; space(); if (take(']')) return;
            while (true) {
                value(depth + 1); space(); if (take(']')) return; expect(','); space();
            }
        } else if (c == '"') string();
        else if (c == 't') literal("true");
        else if (c == 'f') literal("false");
        else if (c == 'n') literal("null");
        else number();
    }
    private void string() {
        expect('"');
        while (at < text.length()) {
            char c = text.charAt(at++);
            if (c == '"') return;
            if (c < 0x20) invalid();
            if (c == '\\') {
                if (at >= text.length()) invalid();
                char escape = text.charAt(at++);
                if (escape == 'u') {
                    for (int index = 0; index < 4; index++) {
                        if (at >= text.length()) invalid();
                        char hex = text.charAt(at++);
                        if (!(hex >= '0' && hex <= '9') && !(hex >= 'a' && hex <= 'f')
                                && !(hex >= 'A' && hex <= 'F')) invalid();
                    }
                } else if ("\"\\/bfnrt".indexOf(escape) < 0) invalid();
            }
        }
        invalid();
    }
    private void number() {
        take('-');
        if (!take('0')) digits();
        if (take('.')) digits();
        if (take('e') || take('E')) { if (!take('+')) take('-'); digits(); }
    }
    private void digits() {
        int first = at;
        while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
        if (first == at) invalid();
    }
    private void literal(String value) {
        if (!text.startsWith(value, at)) invalid();
        at += value.length();
    }
    private void space() {
        while (at < text.length() && " \t\r\n".indexOf(text.charAt(at)) >= 0) at++;
    }
    private boolean take(char c) {
        if (at < text.length() && text.charAt(at) == c) { at++; return true; }
        return false;
    }
    private void expect(char c) { if (!take(c)) invalid(); }
    private void invalid() { throw new IllegalArgumentException("Invalid JSON"); }
}
