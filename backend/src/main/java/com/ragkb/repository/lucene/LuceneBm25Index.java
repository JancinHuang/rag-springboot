package com.ragkb.repository.lucene;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.cjk.CJKAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.IntPoint;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexWriterConfig.OpenMode;
import org.apache.lucene.index.Term;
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
