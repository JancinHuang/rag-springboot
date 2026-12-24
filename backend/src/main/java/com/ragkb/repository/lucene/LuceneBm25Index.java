package com.ragkb.repository.lucene;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.cjk.CJKAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.IntPoint;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexWriterConfig.OpenMode;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.springframework.stereotype.Component;

import com.ragkb.config.Bm25IndexProperties;
import com.ragkb.dto.ChildChunkIndexRow;
import com.ragkb.repository.Bm25IndexCleaner;

import jakarta.annotation.PreDestroy;

/**
 * Local Lucene BM25 index over child chunk text (CJKAnalyzer for Chinese bigram tokenization).
 * The only Bm25IndexCleaner implementation. Index directory comes from app.bm25.index-path.
 */
@Component
public class LuceneBm25Index implements Bm25IndexCleaner {

    private final Bm25IndexProperties properties;
    private final Analyzer analyzer = new CJKAnalyzer();
    private Directory directory;
    private IndexWriter writer;

    public LuceneBm25Index(Bm25IndexProperties properties) {
        this.properties = properties;
    }

    /**
     * Replaces all index entries for the document's chunks. Commits before returning.
     */
    public synchronized void indexChunks(List<ChildChunkIndexRow> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return;
        }
        String docId = chunks.get(0).getDocId();
        try {
            IndexWriter indexWriter = writer();
            indexWriter.deleteDocuments(new Term("docId", docId));
            for (ChildChunkIndexRow row : chunks) {
                Document document = new Document();
                document.add(new StringField("id", row.getId(), Field.Store.YES));
                document.add(new StringField("kbId", row.getKbId(), Field.Store.NO));
                document.add(new StringField("docId", row.getDocId(), Field.Store.NO));
                document.add(new StringField("parentId", row.getParentId(), Field.Store.YES));
                document.add(new StoredField("chunkIndex", row.getChunkIndex()));
                document.add(new IntPoint("chunkIndex", row.getChunkIndex()));
                document.add(new TextField("content", row.getContent() == null ? "" : row.getContent(),
                        Field.Store.YES));
                indexWriter.addDocument(document);
            }
            indexWriter.commit();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to index BM25 documents for docId=" + docId, ex);
        }
    }

    /**
     * BM25 keyword search restricted to one knowledge base. Query text is analyzed with CJKAnalyzer
     * into bigram terms combined with SHOULD; kbId is applied as a FILTER. Returns raw Lucene scores.
     */
    public synchronized List<Bm25Hit> search(String kbId, String queryText, int topK) {
        if (kbId == null || queryText == null || queryText.isBlank() || topK <= 0) {
            return Collections.emptyList();
        }
        Set<String> terms = new LinkedHashSet<>();
        try (TokenStream tokenStream = analyzer.tokenStream("content", queryText)) {
            CharTermAttribute termAttr = tokenStream.addAttribute(CharTermAttribute.class);
            tokenStream.reset();
            while (tokenStream.incrementToken()) {
                terms.add(termAttr.toString());
            }
            tokenStream.end();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to analyze BM25 query", ex);
        }
        if (terms.isEmpty()) {
            return Collections.emptyList();
        }

        BooleanQuery.Builder contentQuery = new BooleanQuery.Builder();
        for (String term : terms) {
            contentQuery.add(new TermQuery(new Term("content", term)), BooleanClause.Occur.SHOULD);
        }
        BooleanQuery.Builder outerQuery = new BooleanQuery.Builder();
        outerQuery.add(contentQuery.build(), BooleanClause.Occur.MUST);
        outerQuery.add(new TermQuery(new Term("kbId", kbId)), BooleanClause.Occur.FILTER);

        try {
            IndexWriter indexWriter = writer();
            try (DirectoryReader reader = DirectoryReader.open(indexWriter)) {
                if (reader.numDocs() == 0) {
                    return Collections.emptyList();
                }
                IndexSearcher searcher = new IndexSearcher(reader);
                TopDocs topDocs = searcher.search(outerQuery.build(), topK);
                List<Bm25Hit> hits = new ArrayList<>(topDocs.scoreDocs.length);
                for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
                    Document document = searcher.doc(scoreDoc.doc);
                    String chunkIndex = document.get("chunkIndex");
                    hits.add(new Bm25Hit(
                            document.get("id"),
                            document.get("parentId"),
                            chunkIndex == null ? 0 : Integer.parseInt(chunkIndex),
                            scoreDoc.score));
                }
                return hits;
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to search BM25 index for kbId=" + kbId, ex);
        }
    }

    public static class Bm25Hit {
        private final String childId;
        private final String parentId;
        private final int chunkIndex;
        private final float score;

        public Bm25Hit(String childId, String parentId, int chunkIndex, float score) {
            this.childId = childId;
            this.parentId = parentId;
            this.chunkIndex = chunkIndex;
            this.score = score;
        }

        public String getChildId() {
            return childId;
        }

        public String getParentId() {
            return parentId;
        }

        public int getChunkIndex() {
            return chunkIndex;
        }

        public float getScore() {
            return score;
        }
    }

    @Override
    public synchronized void removeByKbId(String kbId) {
        deleteByTerm("kbId", kbId);
    }

    @Override
    public synchronized void removeByDocId(String docId) {
        deleteByTerm("docId", docId);
    }

    private void deleteByTerm(String field, String value) {
        if (value == null) {
            return;
        }
        try {
            IndexWriter indexWriter = writer();
            indexWriter.deleteDocuments(new Term(field, value));
            indexWriter.commit();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete BM25 entries by " + field + "=" + value, ex);
        }
    }

    private IndexWriter writer() throws IOException {
        if (writer == null) {
            Path indexPath = Paths.get(properties.getIndexPath()).toAbsolutePath().normalize();
            Files.createDirectories(indexPath);
            directory = FSDirectory.open(indexPath);
            IndexWriterConfig config = new IndexWriterConfig(analyzer);
            config.setOpenMode(OpenMode.CREATE_OR_APPEND);
            writer = new IndexWriter(directory, config);
        }
        return writer;
    }

    @PreDestroy
    public synchronized void close() {
        try {
            if (writer != null) {
                writer.close();
            }
        } catch (IOException ignored) {
            // best effort on shutdown
        } finally {
            try {
                if (directory != null) {
                    directory.close();
                }
            } catch (IOException ignored) {
                // best effort on shutdown
            }
            analyzer.close();
        }
    }
}
