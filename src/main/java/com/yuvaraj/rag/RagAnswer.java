package com.yuvaraj.rag;

import java.util.List;

/**
 * topic = the topic the question was asked in (null = all documents).
 * status = what happened; webSearchAvailable = the UI may offer a web search, which only runs with the user's consent.
 */
public record RagAnswer(String answer, String topic, Status status, boolean webSearchAvailable, List<Source> sources) {

    public enum Status {
        /** Answered from the topic's documents. */
        ANSWERED,
        /** Answered from web pages, after the user agreed to a web search. */
        ANSWERED_FROM_WEB,
        /** The question isn't about the chosen topic. */
        OUT_OF_CONTEXT,
        /** On topic, but the documents don't cover it. */
        NOT_IN_DOCUMENTS,
        /** The web search didn't find an answer either. */
        NOT_FOUND_ON_WEB
    }

    /** score = similarity (higher is closer); preview = start of the chunk; url = set for web sources. */
    public record Source(String document, Double score, String preview, String url) {
    }

    public static RagAnswer outOfContext(String topic) {
        return new RagAnswer(
                "That question is out of context for the topic \"%s\". Ask something about %s, or pick another topic."
                        .formatted(topic, topic),
                topic, Status.OUT_OF_CONTEXT, false, List.of());
    }

    public static RagAnswer notInDocuments(String topic, boolean webSearchAvailable) {
        String answer = topic == null
                ? "I couldn't find anything about that in the ingested documents."
                : "The %s documents don't cover that.".formatted(topic);
        return new RagAnswer(answer, topic, Status.NOT_IN_DOCUMENTS, webSearchAvailable, List.of());
    }

    public static RagAnswer notFoundOnWeb(String topic) {
        return new RagAnswer("I searched the web but couldn't find a reliable answer.",
                topic, Status.NOT_FOUND_ON_WEB, false, List.of());
    }
}
