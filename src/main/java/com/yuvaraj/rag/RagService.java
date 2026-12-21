package com.yuvaraj.rag;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Retrieval + generation, done for every question:
 * find the closest chunks in the local index, then ask the LLM to answer from those chunks only.
 * With a topic, only that topic's chunks are searched and anything else is answered as out of context.
 *
 * Nothing here goes to the internet unless the user agreed: {@link #ask} only says whether a web search
 * could help, and {@link #askWeb} runs it when the UI calls it after the user clicks "Search the web".
 *
 * Written by hand on purpose (instead of Spring AI's QuestionAnswerAdvisor) so every RAG step is visible.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final EmbeddingModel embeddingModel;
    private final WebSearchService webSearch;
    private final TopicService topicService;
    private final TokenTextSplitter splitter = new TokenTextSplitter();
    private final int topK;
    private final double similarityThreshold;

    public RagService(ChatClient.Builder chatClientBuilder,
                      VectorStore vectorStore,
                      EmbeddingModel embeddingModel,
                      WebSearchService webSearch,
                      TopicService topicService,
                      @Value("${rag.top-k:4}") int topK,
                      @Value("${rag.similarity-threshold:0.5}") double similarityThreshold) {
        this.chatClient = chatClientBuilder.build();
        this.vectorStore = vectorStore;
        this.embeddingModel = embeddingModel;
        this.webSearch = webSearch;
        this.topicService = topicService;
        this.topK = topK;
        this.similarityThreshold = similarityThreshold;
    }

    /** Answers from the stored documents only. topic = null searches every document. */
    public RagAnswer ask(String question, String topic) {
        // 1. Retrieve: the question is embedded with the same model and compared to the stored chunks
        SearchRequest.Builder search = SearchRequest.builder()
                .query(question)
                .topK(topK)
                .similarityThreshold(similarityThreshold);
        if (topic != null) {
            search.filterExpression(new FilterExpressionBuilder().eq("topic", topic).build());
        }
        List<Document> hits = vectorStore.similaritySearch(search.build());

        log.debug("Retrieved {} chunks in topic {} for: {}", hits.size(), topic, question);

        if (hits.isEmpty()) {
            return unanswered(question, topic);
        }

        // 2. Augment + 3. Generate
        String answer = generate(question, topic, hits);
        if (RagPrompt.verdict(answer) == RagPrompt.Verdict.ANSWERED) {
            return new RagAnswer(answer, topic, RagAnswer.Status.ANSWERED, false, sources(hits));
        }
        // OFF_TOPIC or NOT_IN_CONTEXT: the small model mixes these up, so the topic check decides
        return unanswered(question, topic);
    }

    /**
     * The documents don't answer it. A separate yes/no topic check tells "wrong topic" (out of context)
     * apart from "right topic, not in the documents" (the only case where a web search is offered).
     */
    private RagAnswer unanswered(String question, String topic) {
        return isOnTopic(question, topic)
                ? RagAnswer.notInDocuments(topic, webSearch.isEnabled())
                : RagAnswer.outOfContext(topic);
    }

    /**
     * Same RAG steps, but over web pages instead of the stored documents. Only called after the user agreed.
     * The pages are chunked and embedded into a throwaway in-memory store, so they are never saved.
     */
    public RagAnswer askWeb(String question, String topic) {
        String query = topic == null ? question : question + " " + topic;
        List<Document> pages = webSearch.search(query).stream()
                .filter(page -> !page.text().isBlank())
                .map(page -> new Document(page.text(), Map.of(
                        "source", page.title() == null ? page.url() : page.title(),
                        "url", page.url())))
                .toList();
        if (pages.isEmpty()) {
            return RagAnswer.notFoundOnWeb(topic);
        }

        SimpleVectorStore pageStore = SimpleVectorStore.builder(embeddingModel).build();
        pageStore.add(splitter.apply(pages));
        List<Document> hits = pageStore.similaritySearch(SearchRequest.builder().query(question).topK(topK).build());
        log.debug("Web: {} pages, {} chunks used for: {}", pages.size(), hits.size(), question);

        String answer = generate(question, topic, hits);
        if (RagPrompt.verdict(answer) != RagPrompt.Verdict.ANSWERED) {
            return RagAnswer.notFoundOnWeb(topic);
        }
        return new RagAnswer(answer, topic, RagAnswer.Status.ANSWERED_FROM_WEB, false, sources(hits));
    }

    private String generate(String question, String topic, List<Document> hits) {
        List<RagPrompt.Chunk> chunks = hits.stream()
                .map(doc -> new RagPrompt.Chunk(metadata(doc, "source"), doc.getText()))
                .toList();
        return chatClient.prompt()
                .system(RagPrompt.system(topic))
                .user(RagPrompt.user(question, chunks))
                .call()
                .content();
    }

    /** On topic if the closest chunk in any topic is in this one, or the model says so. */
    private boolean isOnTopic(String question, String topic) {
        if (topic == null) {
            return true;
        }
        // 1. Embeddings: search every topic; if the nearest chunk belongs to this topic, it's on topic
        List<Document> nearest = vectorStore.similaritySearch(SearchRequest.builder()
                .query(question)
                .topK(1)
                .similarityThreshold(similarityThreshold)
                .build());
        if (!nearest.isEmpty() && topic.equals(nearest.getFirst().getMetadata().get("topic"))) {
            log.debug("Topic check '{}' for {}: nearest chunk is in this topic", topic, question);
            return true;
        }
        // 2. Ask the model, with the topic's document names as hints about what it covers
        String reply = chatClient.prompt()
                .system(RagPrompt.topicCheck(topic, topicService.documents(topic).stream()
                        .map(TopicService.DocumentInfo::name).toList()))
                .user(question)
                .call()
                .content();
        log.debug("Topic check '{}' for {}: model says {}", topic, question, reply);
        return RagPrompt.isOnTopic(reply);
    }

    private static List<RagAnswer.Source> sources(List<Document> hits) {
        return hits.stream()
                .map(doc -> new RagAnswer.Source(metadata(doc, "source"), doc.getScore(), preview(doc.getText()),
                        doc.getMetadata().containsKey("url") ? metadata(doc, "url") : null))
                .toList();
    }

    private static String metadata(Document doc, String key) {
        Object value = doc.getMetadata().get(key);
        return value != null ? value.toString() : "unknown";
    }

    private static String preview(String text) {
        String clean = text.strip().replaceAll("\\s+", " ");
        return clean.length() <= 160 ? clean : clean.substring(0, 160) + "...";
    }
}
