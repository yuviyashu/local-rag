package com.yuvaraj.rag;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

/** Lists topics and their documents; every chunk carries "topic" and "source" metadata. */
@Service
public class TopicService {

    public record Topic(String name, int documents, int chunks) {
    }

    public record DocumentInfo(String name, int chunks) {
    }

    private final LuceneVectorStore vectorStore;

    public TopicService(LuceneVectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public List<Topic> topics() {
        return vectorStore.chunkCounts().entrySet().stream()
                .map(topic -> new Topic(topic.getKey(), topic.getValue().size(),
                        topic.getValue().values().stream().mapToInt(Integer::intValue).sum()))
                .toList();
    }

    /** The documents in one topic, e.g. "royal-rumble-2026.md" with its chunk count. */
    public List<DocumentInfo> documents(String topic) {
        return vectorStore.chunkCounts().getOrDefault(topic, Map.of()).entrySet().stream()
                .map(doc -> new DocumentInfo(doc.getKey(), doc.getValue()))
                .toList();
    }
}
