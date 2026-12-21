package com.yuvaraj.rag;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Builds the prompt sent to the LLM. Kept as plain static code so it can be unit tested
 * without Ollama or a database.
 */
public final class RagPrompt {

    /** The model replies with exactly this when the question isn't about the chosen topic. */
    public static final String OFF_TOPIC = "OFF_TOPIC";

    /** The model replies with exactly this when the question is on topic but the context doesn't answer it. */
    public static final String NOT_IN_CONTEXT = "NOT_IN_CONTEXT";

    /** What the model's reply means. */
    public enum Verdict { ANSWERED, OFF_TOPIC, NOT_IN_CONTEXT }

    private static final String RULES = """
            Rules:
            - Answer in one to three complete sentences, in your own words. Do not copy the context.
            - End each sentence with the context numbers it came from, like [1] or [2][3].
            - If the context does not answer the question, reply with exactly %s and nothing else.
            """.formatted(NOT_IN_CONTEXT);

    private RagPrompt() {
    }

    public record Chunk(String source, String text) {
    }

    /** System prompt; with a topic, questions about anything else must be refused as off topic. */
    public static String system(String topic) {
        if (topic == null) {
            return "You are a helpful assistant that answers questions using ONLY the numbered context below.\n" + RULES;
        }
        return """
                You are a helpful assistant for the topic "%s". Answer using ONLY the numbered context below.
                If the question is not about %s, reply with exactly %s and nothing else.
                """.formatted(topic, topic, OFF_TOPIC) + RULES;
    }

    /** Used when the documents don't answer: is the question about the topic at all? */
    public static String topicCheck(String topic, List<String> documents) {
        return """
                You classify questions for a document search app. The user picked the topic "%s".
                The documents in this topic are: %s
                Reply YES if the question belongs to that topic, even if it asks about a different year, person or detail than the documents cover.
                Reply NO only if the question is clearly about a different subject.
                Reply with exactly one word: YES or NO.
                """.formatted(topic, String.join(", ", documents));
    }

    public static boolean isOnTopic(String reply) {
        return reply != null && reply.strip().toUpperCase().startsWith("YES");
    }

    public static Verdict verdict(String answer) {
        if (answer == null || answer.isBlank() || answer.contains(NOT_IN_CONTEXT)) {
            return Verdict.NOT_IN_CONTEXT;
        }
        return answer.contains(OFF_TOPIC) ? Verdict.OFF_TOPIC : Verdict.ANSWERED;
    }

    /** Numbers each chunk so the model can cite it: [1] (source) text ... */
    public static String context(List<Chunk> chunks) {
        return IntStream.range(0, chunks.size())
                .mapToObj(i -> "[%d] (%s)%n%s".formatted(i + 1, chunks.get(i).source(), chunks.get(i).text().strip()))
                .collect(Collectors.joining("\n\n"));
    }

    public static String user(String question, List<Chunk> chunks) {
        return """
                Context:
                %s

                Question: %s
                """.formatted(context(chunks), question.strip());
    }
}
