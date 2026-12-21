package com.yuvaraj.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

class LuceneVectorStoreTest {

    /** Bag-of-words embedding: texts sharing words get similar vectors. No Ollama needed. */
    static class WordEmbeddingModel implements EmbeddingModel {

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> embeddings = new java.util.ArrayList<>();
            for (int i = 0; i < request.getInstructions().size(); i++) {
                embeddings.add(new Embedding(vector(request.getInstructions().get(i)), i));
            }
            return new EmbeddingResponse(embeddings);
        }

        @Override
        public float[] embed(Document document) {
            return vector(document.getText());
        }

        private static float[] vector(String text) {
            float[] v = new float[64];
            for (String word : text.toLowerCase().split("\\W+")) {
                if (!word.isEmpty()) {
                    v[Math.floorMod(word.hashCode(), v.length)] += 1;
                }
            }
            return v;
        }
    }

    @TempDir
    Path dir;

    LuceneVectorStore store;
    final FilterExpressionBuilder b = new FilterExpressionBuilder();

    @BeforeEach
    void open() throws Exception {
        store = new LuceneVectorStore(dir, new WordEmbeddingModel());
        store.add(List.of(
                doc("Brock Lesnar ended the Undertaker streak at WrestleMania", "WWE", "streak.md"),
                doc("Roman Reigns won the Royal Rumble", "WWE", "rumble.md"),
                doc("The RBI raised the repo rate to six percent", "India", "rbi.md")));
    }

    @AfterEach
    void close() throws Exception {
        store.close();
    }

    @Test
    void findsTheClosestChunkWithItsMetadataAndCosineScore() {
        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query("who ended the Undertaker streak").topK(1).build());

        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().getMetadata()).containsEntry("source", "streak.md").containsEntry("topic", "WWE");
        assertThat(hits.getFirst().getScore()).isBetween(0.0, 1.0);
    }

    @Test
    void searchesOnlyTheChosenTopic() {
        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query("who ended the Undertaker streak").topK(4)
                .filterExpression(b.eq("topic", "India").build()).build());

        assertThat(hits).extracting(d -> d.getMetadata().get("topic")).containsOnly("India");
    }

    @Test
    void similarityThresholdDropsWeakMatches() {
        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query("sourdough bread recipe").topK(4).similarityThreshold(0.5).build());

        assertThat(hits).isEmpty();
    }

    @Test
    void replaceSwapsADocumentWithoutDuplicates() {
        store.replace(b.and(b.eq("topic", "WWE"), b.eq("source", "rumble.md")).build(),
                List.of(doc("Jey Uso won the 2025 Royal Rumble", "WWE", "rumble.md")));

        assertThat(store.chunkCounts()).isEqualTo(Map.of(
                "WWE", Map.of("streak.md", 1, "rumble.md", 1),
                "India", Map.of("rbi.md", 1)));
        assertThat(store.similaritySearch(SearchRequest.builder().query("Royal Rumble winner").topK(1).build())
                .getFirst().getText()).contains("Jey Uso");
    }

    @Test
    void deletesByFilterAndKeepsDataAcrossRestarts() throws Exception {
        store.delete(b.eq("topic", "WWE").build());
        store.close();

        store = new LuceneVectorStore(dir, new WordEmbeddingModel());
        assertThat(store.chunkCounts()).isEqualTo(Map.of("India", Map.of("rbi.md", 1)));
    }

    private static Document doc(String text, String topic, String source) {
        return new Document(text, Map.of("topic", topic, "source", source));
    }
}
