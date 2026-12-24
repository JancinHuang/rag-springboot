package com.ragkb.ingest;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * Parent/child chunker operating on Unicode code points:
 * - parent chunk: up to 1000 code points, sequential, no overlap; parent_index 0..n-1
 * - child chunk: up to 300 code points, sliding window with 50 code point overlap (step 250)
 *   inside each parent; chunk_index restarts at 0 within every parent
 * - charStart/charEnd are absolute code-point offsets into the normalized document text [start, end)
 */
@Component
public class TextChunker {

    public static final int PARENT_SIZE = 1000;
    public static final int CHILD_SIZE = 300;
    public static final int CHILD_OVERLAP = 50;
    public static final int CHILD_STEP = CHILD_SIZE - CHILD_OVERLAP;

    public List<ParentChunk> chunk(String normalizedText) {
        List<ParentChunk> parents = new ArrayList<>();
        if (normalizedText == null || normalizedText.isEmpty()) {
            return parents;
        }
        int[] codePoints = normalizedText.codePoints().toArray();
        int total = codePoints.length;
        int parentIndex = 0;
        for (int parentStart = 0; parentStart < total; parentStart += PARENT_SIZE) {
            int parentEnd = Math.min(parentStart + PARENT_SIZE, total);
            List<ChildChunk> children = new ArrayList<>();
            int childIndex = 0;
            int childStart = parentStart;
            while (childStart < parentEnd) {
                int childEnd = Math.min(childStart + CHILD_SIZE, parentEnd);
                children.add(new ChildChunk(
                        childIndex,
                        new String(codePoints, childStart, childEnd - childStart),
                        childStart,
                        childEnd));
                if (childEnd == parentEnd) {
                    break;
                }
                childStart += CHILD_STEP;
                childIndex++;
            }
            parents.add(new ParentChunk(
                    parentIndex,
                    new String(codePoints, parentStart, parentEnd - parentStart),
                    parentStart,
                    parentEnd,
                    children));
            parentIndex++;
        }
        return parents;
    }

    public static class ParentChunk {
        private final int parentIndex;
        private final String content;
        private final int charStart;
        private final int charEnd;
        private final List<ChildChunk> children;

        public ParentChunk(int parentIndex, String content, int charStart, int charEnd, List<ChildChunk> children) {
            this.parentIndex = parentIndex;
            this.content = content;
            this.charStart = charStart;
            this.charEnd = charEnd;
            this.children = children;
        }

        public int getParentIndex() {
            return parentIndex;
        }

        public String getContent() {
            return content;
        }

        public int getCharStart() {
            return charStart;
        }

        public int getCharEnd() {
            return charEnd;
        }

        public List<ChildChunk> getChildren() {
            return children;
        }
    }

    public static class ChildChunk {
        private final int chunkIndex;
        private final String content;
        private final int charStart;
        private final int charEnd;

        public ChildChunk(int chunkIndex, String content, int charStart, int charEnd) {
            this.chunkIndex = chunkIndex;
            this.content = content;
            this.charStart = charStart;
            this.charEnd = charEnd;
        }

        public int getChunkIndex() {
            return chunkIndex;
        }

        public String getContent() {
            return content;
        }

        public int getCharStart() {
            return charStart;
        }

        public int getCharEnd() {
            return charEnd;
        }
    }
}
