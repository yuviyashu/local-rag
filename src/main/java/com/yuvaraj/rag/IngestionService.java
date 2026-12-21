package com.yuvaraj.rag;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

/**
 * Ingestion = the librarian's job, done once per document:
 * read the file, cut it into chunks, turn each chunk into a vector, file it in the local index.
 * Every chunk is tagged with a topic (e.g. "WWE") and its file name, so questions can be answered
 * within one topic and a document can be replaced or deleted later.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final LuceneVectorStore vectorStore;
    private final DocumentTextReader reader;
    private final TokenTextSplitter splitter = new TokenTextSplitter();

    public IngestionService(LuceneVectorStore vectorStore, DocumentTextReader reader) {
        this.vectorStore = vectorStore;
        this.reader = reader;
    }

    /**
     * Reads one file (PDF, DOCX, MD, TXT, HTML), chunks it and stores the embeddings under a topic.
     * Uploading a file with the same name into the same topic replaces the old version.
     */
    public int ingest(Resource resource, String sourceName, String topic) {
        List<Document> chunks = chunks(resource, sourceName, topic);
        if (chunks.isEmpty()) {
            // Text too short to be worth a chunk (the splitter drops tiny fragments)
            throw new DocumentTextReader.NoTextException(sourceName);
        }
        vectorStore.replace(document(topic, sourceName), chunks);
        log.info("Ingested '{}' into topic '{}' as {} chunks", sourceName, topic, chunks.size());
        return chunks.size();
    }

    public void deleteDocument(String topic, String sourceName) {
        vectorStore.delete(document(topic, sourceName));
        log.info("Deleted '{}' from topic '{}'", sourceName, topic);
    }

    public void deleteTopic(String topic) {
        vectorStore.delete(new FilterExpressionBuilder().eq("topic", topic).build());
        log.info("Deleted topic '{}'", topic);
    }

    private List<Document> chunks(Resource resource, String sourceName, String topic) {
        // 1. Read: Tika extracts plain text from almost any format
        List<Document> documents = reader.read(resource, sourceName);
        documents.forEach(doc -> {
            doc.getMetadata().put("source", sourceName);
            doc.getMetadata().put("topic", topic);
        });
        // 2. Split: ~800-token chunks so each fits comfortably in the prompt
        //    (3. Embed + store happens in the vector store)
        return splitter.apply(documents);
    }

    private static Filter.Expression document(String topic, String sourceName) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        return b.and(b.eq("topic", topic), b.eq("source", sourceName)).build();
    }
}
