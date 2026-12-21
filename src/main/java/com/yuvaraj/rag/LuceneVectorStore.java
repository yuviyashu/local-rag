package com.yuvaraj.rag;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexableField;
import org.apache.lucene.index.MultiBits;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.TieredMergePolicy;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.apache.lucene.search.BooleanClause.Occur;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.MatchAllDocsQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.Bits;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

/**
 * A vector store kept in a Lucene index folder on the user's disk, so the app needs no database server.
 * Lucene's HNSW vector index handles far more chunks than one person's documents.
 *
 * Each chunk is one Lucene document: id, text, a normalised embedding, and its metadata
 * (topic, source, ...) as exact-match fields so searches and deletes can filter on them.
 * Only the filters this app uses are supported: ==, !=, AND, OR, NOT.
 *
 * Deleting is immediate on disk: Lucene normally only marks deleted chunks and drops them at a later
 * merge, leaving their text in the index files until then. Every delete here rewrites the affected
 * files first, so a deleted document's text is gone once the call returns.
 */
public class LuceneVectorStore implements VectorStore, AutoCloseable {

    private static final String ID = "id";
    private static final String TEXT = "text";
    private static final String VECTOR = "vector";
    private static final String META = "meta.";
    private static final int EMBED_BATCH = 32;
    private static final int MAX_INDEXED_VALUE = 1000;

    private final EmbeddingModel embeddingModel;
    private final Directory directory;
    private final IndexWriter writer;
    private final SearcherManager searchers;

    public LuceneVectorStore(Path indexDir, EmbeddingModel embeddingModel) throws IOException {
        Files.createDirectories(indexDir);
        this.embeddingModel = embeddingModel;
        this.directory = FSDirectory.open(indexDir);
        TieredMergePolicy mergePolicy = new TieredMergePolicy();
        mergePolicy.setForceMergeDeletesPctAllowed(0); // erase even a single deleted chunk (default skips < 10%)
        this.writer = new IndexWriter(directory, new IndexWriterConfig(new StandardAnalyzer()).setMergePolicy(mergePolicy));
        this.searchers = new SearcherManager(writer, null);
    }

    @Override
    public String getName() {
        return "LuceneVectorStore";
    }

    @Override
    public void add(List<Document> documents) {
        replace(null, documents);
    }

    /**
     * Deletes what matches the filter and adds the documents in one commit, so a search never sees
     * a half-replaced topic. Embedding happens first, before anything is changed.
     */
    public synchronized void replace(Filter.Expression filter, List<Document> documents) {
        List<org.apache.lucene.document.Document> docs = toLucene(documents);
        try {
            if (filter != null) {
                writer.deleteDocuments(toQuery(filter));
            }
            writer.addDocuments(docs);
            eraseDeleted();
            commit();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized void delete(List<String> ids) {
        try {
            writer.deleteDocuments(ids.stream().map(id -> new Term(ID, id)).toArray(Term[]::new));
            eraseDeleted();
            commit();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized void delete(Filter.Expression filter) {
        try {
            writer.deleteDocuments(toQuery(filter));
            eraseDeleted();
            commit();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<Document> similaritySearch(SearchRequest request) {
        float[] query = normalise(embeddingModel.embed(request.getQuery()));
        Query filter = request.hasFilterExpression() ? toQuery(request.getFilterExpression()) : null;
        Query knn = new KnnFloatVectorQuery(VECTOR, query, request.getTopK(), filter);
        double threshold = request.getSimilarityThreshold();

        return withSearcher(searcher -> {
            TopDocs top = searcher.search(knn, request.getTopK());
            StoredFields fields = searcher.storedFields();
            List<Document> results = new ArrayList<>();
            for (ScoreDoc hit : top.scoreDocs) {
                // Lucene scores dot products of unit vectors as (1 + cosine) / 2; turn it back into cosine
                double similarity = 2.0 * hit.score - 1.0;
                if (threshold > SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL && similarity < threshold) {
                    continue;
                }
                results.add(toDocument(fields.document(hit.doc), similarity));
            }
            return results;
        });
    }

    /** Chunk counts per topic, then per source document. Reads stored fields only, no embeddings. */
    public Map<String, Map<String, Integer>> chunkCounts() {
        String topicField = META + "topic";
        String sourceField = META + "source";
        return withSearcher(searcher -> {
            IndexReader reader = searcher.getIndexReader();
            Bits live = MultiBits.getLiveDocs(reader);
            StoredFields fields = reader.storedFields();
            Map<String, Map<String, Integer>> counts = new TreeMap<>();
            for (int i = 0; i < reader.maxDoc(); i++) {
                if (live != null && !live.get(i)) {
                    continue;
                }
                org.apache.lucene.document.Document doc = fields.document(i, Set.of(topicField, sourceField));
                String topic = doc.get(topicField);
                if (topic != null) {
                    String source = doc.get(sourceField) == null ? "unknown" : doc.get(sourceField);
                    counts.computeIfAbsent(topic, t -> new TreeMap<>()).merge(source, 1, Integer::sum);
                }
            }
            return counts;
        });
    }

    @Override
    public synchronized void close() throws IOException {
        searchers.close();
        writer.close();
        directory.close();
    }

    /** Rewrites index files that contain deleted chunks, so their text no longer exists on disk. */
    private void eraseDeleted() throws IOException {
        if (writer.hasDeletions()) {
            writer.forceMergeDeletes(true);
        }
    }

    private void commit() throws IOException {
        writer.commit();
        searchers.maybeRefreshBlocking();
        // Old files are released once searches move to the new reader; remove them now (needed on Windows)
        writer.deleteUnusedFiles();
    }

    private interface SearcherWork<T> {
        T run(IndexSearcher searcher) throws IOException;
    }

    private <T> T withSearcher(SearcherWork<T> work) {
        try {
            IndexSearcher searcher = searchers.acquire();
            try {
                return work.run(searcher);
            } finally {
                searchers.release(searcher);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private List<org.apache.lucene.document.Document> toLucene(List<Document> documents) {
        List<org.apache.lucene.document.Document> docs = new ArrayList<>(documents.size());
        for (int start = 0; start < documents.size(); start += EMBED_BATCH) {
            List<Document> batch = documents.subList(start, Math.min(start + EMBED_BATCH, documents.size()));
            List<float[]> vectors = embeddingModel.embed(batch.stream().map(Document::getText).toList());
            for (int i = 0; i < batch.size(); i++) {
                docs.add(toLucene(batch.get(i), normalise(vectors.get(i))));
            }
        }
        return docs;
    }

    private static org.apache.lucene.document.Document toLucene(Document document, float[] vector) {
        org.apache.lucene.document.Document doc = new org.apache.lucene.document.Document();
        doc.add(new StringField(ID, document.getId(), Field.Store.YES));
        doc.add(new TextField(TEXT, document.getText(), Field.Store.YES));
        doc.add(new KnnFloatVectorField(VECTOR, vector, VectorSimilarityFunction.DOT_PRODUCT));
        document.getMetadata().forEach((key, value) -> {
            if (value == null) {
                return;
            }
            String text = value.toString();
            // Short values are indexed for filtering; long ones (rare Tika metadata) are only stored
            doc.add(text.length() <= MAX_INDEXED_VALUE
                    ? new StringField(META + key, text, Field.Store.YES)
                    : new StoredField(META + key, text));
        });
        return doc;
    }

    private static Document toDocument(org.apache.lucene.document.Document doc, double similarity) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        for (IndexableField field : doc.getFields()) {
            if (field.name().startsWith(META)) {
                metadata.put(field.name().substring(META.length()), field.stringValue());
            }
        }
        return Document.builder()
                .id(doc.get(ID))
                .text(doc.get(TEXT))
                .metadata(metadata)
                .score(similarity)
                .build();
    }

    /** Unit length, so Lucene's fast dot product equals cosine similarity. */
    static float[] normalise(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += v * v;
        }
        double norm = Math.sqrt(sum);
        float[] unit = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            unit[i] = norm == 0 ? 0 : (float) (vector[i] / norm);
        }
        return unit;
    }

    static Query toQuery(Filter.Operand operand) {
        if (operand instanceof Filter.Group group) {
            return toQuery(group.content());
        }
        if (!(operand instanceof Filter.Expression expression)) {
            throw new UnsupportedOperationException("Unsupported filter operand: " + operand);
        }
        return switch (expression.type()) {
            case EQ -> term(expression);
            case NE -> new BooleanQuery.Builder()
                    .add(new MatchAllDocsQuery(), Occur.MUST)
                    .add(term(expression), Occur.MUST_NOT)
                    .build();
            case AND -> new BooleanQuery.Builder()
                    .add(toQuery(expression.left()), Occur.MUST)
                    .add(toQuery(expression.right()), Occur.MUST)
                    .build();
            case OR -> new BooleanQuery.Builder()
                    .add(toQuery(expression.left()), Occur.SHOULD)
                    .add(toQuery(expression.right()), Occur.SHOULD)
                    .setMinimumNumberShouldMatch(1)
                    .build();
            case NOT -> new BooleanQuery.Builder()
                    .add(new MatchAllDocsQuery(), Occur.MUST)
                    .add(toQuery(expression.left()), Occur.MUST_NOT)
                    .build();
            default -> throw new UnsupportedOperationException("Unsupported filter: " + expression.type());
        };
    }

    private static Query term(Filter.Expression expression) {
        if (!(expression.left() instanceof Filter.Key key) || !(expression.right() instanceof Filter.Value value)) {
            throw new UnsupportedOperationException("Expected key == value, got: " + expression);
        }
        return new TermQuery(new Term(META + key.key(), String.valueOf(value.value())));
    }
}
