package com.ragkb.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    private static String sliceCodePoints(String text, int startCodePoint, int endCodePoint) {
        return text.codePoints()
                .skip(startCodePoint)
                .limit(endCodePoint - startCodePoint)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static boolean hasLoneSurrogate(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> childRanges(TextChunker.ParentChunk parent) {
        List<String> ranges = new ArrayList<>();
        for (TextChunker.ChildChunk child : parent.getChildren()) {
            ranges.add(child.getCharStart() + "-" + child.getCharEnd());
        }
        return ranges;
    }

    @Test
    void emptyAndNullInputProduceNoChunks() {
        assertTrue(chunker.chunk(null).isEmpty());
        assertTrue(chunker.chunk("").isEmpty());
    }

    @Test
    void shortTextProducesSingleParentAndSingleChild() {
        List<TextChunker.ParentChunk> parents = chunker.chunk("abc");

        assertEquals(1, parents.size());
        TextChunker.ParentChunk parent = parents.get(0);
        assertEquals(0, parent.getParentIndex());
        assertEquals("abc", parent.getContent());
        assertEquals(0, parent.getCharStart());
        assertEquals(3, parent.getCharEnd());
        assertEquals(1, parent.getChildren().size());

        TextChunker.ChildChunk child = parent.getChildren().get(0);
        assertEquals(0, child.getChunkIndex());
        assertEquals("abc", child.getContent());
        assertEquals(0, child.getCharStart());
        assertEquals(3, child.getCharEnd());
    }

    @Test
    void parentChunksAreSequential1000CodePointsWithoutOverlap() {
        String text = "0123456789".repeat(250); // 2500 ASCII code points

        List<TextChunker.ParentChunk> parents = chunker.chunk(text);

        assertEquals(3, parents.size());
        assertEquals(0, parents.get(0).getParentIndex());
        assertEquals(0, parents.get(0).getCharStart());
        assertEquals(1000, parents.get(0).getCharEnd());
        assertEquals(text.substring(0, 1000), parents.get(0).getContent());

        assertEquals(1, parents.get(1).getParentIndex());
        assertEquals(1000, parents.get(1).getCharStart());
        assertEquals(2000, parents.get(1).getCharEnd());
        assertEquals(text.substring(1000, 2000), parents.get(1).getContent());

        assertEquals(2, parents.get(2).getParentIndex());
        assertEquals(2000, parents.get(2).getCharStart());
        assertEquals(2500, parents.get(2).getCharEnd());
        assertEquals(text.substring(2000, 2500), parents.get(2).getContent());
    }

    @Test
    void childChunksUse300SizeWith50OverlapInsideParent() {
        String text = "abcdefghij".repeat(100); // 1000 ASCII code points

        List<TextChunker.ParentChunk> parents = chunker.chunk(text);

        assertEquals(1, parents.size());
        TextChunker.ParentChunk parent = parents.get(0);
        List<TextChunker.ChildChunk> children = parent.getChildren();
        assertEquals(4, children.size());

        assertEquals(0, children.get(0).getChunkIndex());
        assertEquals(0, children.get(0).getCharStart());
        assertEquals(300, children.get(0).getCharEnd());
        assertEquals(text.substring(0, 300), children.get(0).getContent());

        assertEquals(1, children.get(1).getChunkIndex());
        assertEquals(250, children.get(1).getCharStart());
        assertEquals(550, children.get(1).getCharEnd());
        assertEquals(text.substring(250, 550), children.get(1).getContent());

        assertEquals(2, children.get(2).getChunkIndex());
        assertEquals(500, children.get(2).getCharStart());
        assertEquals(800, children.get(2).getCharEnd());
        assertEquals(text.substring(500, 800), children.get(2).getContent());

        assertEquals(3, children.get(3).getChunkIndex());
        assertEquals(750, children.get(3).getCharStart());
        assertEquals(1000, children.get(3).getCharEnd());
        assertEquals(text.substring(750, 1000), children.get(3).getContent());

        // Adjacent children overlap by exactly 50 code points.
        for (int i = 1; i < children.size(); i++) {
            String previousTail = children.get(i - 1).getContent().substring(250);
            String currentHead = children.get(i).getContent().substring(0, 50);
            assertEquals(previousTail, currentHead);
            assertEquals(50, previousTail.length());
        }
    }

    @Test
    void childChunkIndexRestartsAtZeroForEachParent() {
        String text = "y".repeat(2500);

        List<TextChunker.ParentChunk> parents = chunker.chunk(text);

        assertEquals(3, parents.size());
        for (TextChunker.ParentChunk parent : parents) {
            assertEquals(0, parent.getChildren().get(0).getChunkIndex());
        }
        assertEquals(4, parents.get(0).getChildren().size());
        assertEquals(4, parents.get(1).getChildren().size());
        assertEquals(2, parents.get(2).getChildren().size()); // 500 code points: 0..300, 250..500
    }

    @Test
    void childBoundaryCases() {
        // parent length 300 -> one child
        TextChunker.ParentChunk p300 = chunker.chunk("a".repeat(300)).get(0);
        assertEquals(1, p300.getChildren().size());
        assertEquals(List.of("0-300"), childRanges(p300));

        // parent length 301 -> 0..300, 250..301
        TextChunker.ParentChunk p301 = chunker.chunk("a".repeat(301)).get(0);
        assertEquals(2, p301.getChildren().size());
        assertEquals(List.of("0-300", "250-301"), childRanges(p301));

        // parent length 550 -> 0..300, 250..550
        TextChunker.ParentChunk p550 = chunker.chunk("a".repeat(550)).get(0);
        assertEquals(2, p550.getChildren().size());
        assertEquals(List.of("0-300", "250-550"), childRanges(p550));

        // parent length 551 -> 0..300, 250..550, 500..551
        TextChunker.ParentChunk p551 = chunker.chunk("a".repeat(551)).get(0);
        assertEquals(3, p551.getChildren().size());
        assertEquals(List.of("0-300", "250-550", "500-551"), childRanges(p551));
    }

    @Test
    void offsetsAreUnicodeCodePointsNotUtf16Units() {
        String emoji = "😀"; // 1 code point, 2 UTF-16 chars
        String text = emoji.repeat(1200);
        assertEquals(1200, text.codePointCount(0, text.length()));
        assertEquals(2400, text.length());

        List<TextChunker.ParentChunk> parents = chunker.chunk(text);

        assertEquals(2, parents.size());
        TextChunker.ParentChunk first = parents.get(0);
        assertEquals(0, first.getParentIndex());
        assertEquals(0, first.getCharStart());
        assertEquals(1000, first.getCharEnd());
        assertEquals(1000, first.getContent().codePointCount(0, first.getContent().length()));
        assertEquals(2000, first.getContent().length());
        assertFalse(hasLoneSurrogate(first.getContent()));

        TextChunker.ParentChunk second = parents.get(1);
        assertEquals(1, second.getParentIndex());
        assertEquals(1000, second.getCharStart());
        assertEquals(1200, second.getCharEnd());
        assertEquals(200, second.getContent().codePointCount(0, second.getContent().length()));
        assertFalse(hasLoneSurrogate(second.getContent()));

        // Child offsets are code point offsets too: 0..300, 250..550, 500..800, 750..1000.
        assertEquals(4, first.getChildren().size());
        TextChunker.ChildChunk firstChild = first.getChildren().get(0);
        assertEquals(0, firstChild.getCharStart());
        assertEquals(300, firstChild.getCharEnd());
        assertEquals(300, firstChild.getContent().codePointCount(0, firstChild.getContent().length()));
        assertEquals(600, firstChild.getContent().length());
        assertFalse(hasLoneSurrogate(firstChild.getContent()));
    }

    @Test
    void parentBoundarySlicesByCodePointsWithoutWordAwareness() {
        // "abc" repeated: the 1000 code point parent boundary cuts in the middle of a token.
        String text = "abc".repeat(700); // 2100 code points

        List<TextChunker.ParentChunk> parents = chunker.chunk(text);

        assertEquals(3, parents.size());
        assertEquals(text.substring(0, 1000), parents.get(0).getContent());
        assertEquals(text.substring(1000, 2000), parents.get(1).getContent());
        assertEquals(text.substring(2000, 2100), parents.get(2).getContent());
        // The first parent ends with "a" (not a word/sentence boundary).
        assertTrue(parents.get(0).getContent().endsWith("a"));
    }

    @Test
    void charOffsetsMatchOriginalTextSlices() {
        // 4 code points / 5 UTF-16 units per unit (ASCII + CJK + emoji + ASCII)
        String text = "A中😀b".repeat(300); // 1200 code points

        List<TextChunker.ParentChunk> parents = chunker.chunk(text);

        assertEquals(2, parents.size());
        for (TextChunker.ParentChunk parent : parents) {
            assertEquals(sliceCodePoints(text, parent.getCharStart(), parent.getCharEnd()),
                    parent.getContent());
            for (TextChunker.ChildChunk child : parent.getChildren()) {
                assertEquals(sliceCodePoints(text, child.getCharStart(), child.getCharEnd()),
                        child.getContent());
                assertTrue(child.getCharStart() >= parent.getCharStart());
                assertTrue(child.getCharEnd() <= parent.getCharEnd());
            }
        }
    }
}
