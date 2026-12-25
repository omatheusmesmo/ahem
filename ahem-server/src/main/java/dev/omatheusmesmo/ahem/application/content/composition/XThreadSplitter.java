package dev.omatheusmesmo.ahem.application.content.composition;

import java.util.ArrayList;
import java.util.List;

import dev.omatheusmesmo.ahem.application.content.XTextLength;

/**
 * Splits a text into the posts of an X thread: at blank lines first, then at sentence ends, packing as
 * much as fits into each post. Every post is a piece of the original text and only the whitespace at the
 * cuts is left out. A sentence that does not fit on its own stays whole, for the caller to report.
 */
final class XThreadSplitter {

    private static final String LATIN_TERMINATORS = ".!?\u2026";
    private static final String CJK_TERMINATORS = "\u3002\uFF01\uFF1F";
    private static final String CLOSERS = "\"')]}\u201D\u2019\u00BB\u300D\u300F\uFF09";

    private XThreadSplitter() {
    }

    static List<String> split(String body, int maxLength) {
        String text = body.strip();
        if (XTextLength.length(text) <= maxLength) {
            return List.of(text);
        }
        List<Span> units = new ArrayList<>();
        for (Span paragraph : paragraphs(text)) {
            if (fits(text, paragraph.start(), paragraph.end(), maxLength)) {
                units.add(paragraph);
            } else {
                units.addAll(sentences(text, paragraph));
            }
        }
        List<String> posts = new ArrayList<>();
        int start = units.getFirst().start();
        int end = units.getFirst().end();
        for (Span unit : units.subList(1, units.size())) {
            if (fits(text, start, unit.end(), maxLength)) {
                end = unit.end();
            } else {
                posts.add(text.substring(start, end));
                start = unit.start();
                end = unit.end();
            }
        }
        posts.add(text.substring(start, end));
        return List.copyOf(posts);
    }

    private static boolean fits(String text, int start, int end, int maxLength) {
        return XTextLength.length(text.substring(start, end)) <= maxLength;
    }

    private static List<Span> paragraphs(String text) {
        List<Span> paragraphs = new ArrayList<>();
        int start = -1;
        int end = -1;
        int lineStart = 0;
        while (lineStart < text.length()) {
            int newline = text.indexOf('\n', lineStart);
            int lineEnd = newline < 0 ? text.length() : newline;
            Span line = trimmed(text, lineStart, lineEnd);
            if (line.start() < line.end()) {
                start = start < 0 ? line.start() : start;
                end = line.end();
            } else if (start >= 0) {
                paragraphs.add(new Span(start, end));
                start = -1;
            }
            lineStart = lineEnd + 1;
        }
        if (start >= 0) {
            paragraphs.add(new Span(start, end));
        }
        return paragraphs;
    }

    private static List<Span> sentences(String text, Span paragraph) {
        List<Span> sentences = new ArrayList<>();
        int start = paragraph.start();
        int index = start;
        while (index < paragraph.end()) {
            char current = text.charAt(index);
            boolean latin = LATIN_TERMINATORS.indexOf(current) >= 0;
            boolean cjk = CJK_TERMINATORS.indexOf(current) >= 0;
            index++;
            if (!latin && !cjk) {
                continue;
            }
            while (index < paragraph.end() && isTrailer(text.charAt(index))) {
                index++;
            }
            if (index >= paragraph.end() || cjk || Character.isWhitespace(text.charAt(index))) {
                sentences.add(trimmed(text, start, index));
                while (index < paragraph.end() && Character.isWhitespace(text.charAt(index))) {
                    index++;
                }
                start = index;
            }
        }
        if (start < paragraph.end()) {
            sentences.add(trimmed(text, start, paragraph.end()));
        }
        return sentences;
    }

    private static boolean isTrailer(char character) {
        return CLOSERS.indexOf(character) >= 0 || LATIN_TERMINATORS.indexOf(character) >= 0
                || CJK_TERMINATORS.indexOf(character) >= 0;
    }

    private static Span trimmed(String text, int start, int end) {
        int from = start;
        int to = end;
        while (from < to && Character.isWhitespace(text.charAt(from))) {
            from++;
        }
        while (to > from && Character.isWhitespace(text.charAt(to - 1))) {
            to--;
        }
        return new Span(from, to);
    }

    private record Span(int start, int end) {
    }
}
