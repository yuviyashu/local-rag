package com.yuvaraj.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RagPromptTest {

    @Test
    void numbersEachChunkWithItsSource() {
        List<RagPrompt.Chunk> chunks = List.of(
                new RagPrompt.Chunk("policy.md", "MRI needs prior authorization."),
                new RagPrompt.Chunk("faq.md", "Decisions take 3 business days."));

        String context = RagPrompt.context(chunks);

        assertThat(context)
                .contains("[1] (policy.md)")
                .contains("MRI needs prior authorization.")
                .contains("[2] (faq.md)")
                .contains("Decisions take 3 business days.");
    }

    @Test
    void userPromptContainsContextAndQuestion() {
        String prompt = RagPrompt.user("  Does an MRI need approval?  ",
                List.of(new RagPrompt.Chunk("policy.md", "MRI needs prior authorization.")));

        assertThat(prompt)
                .contains("Context:")
                .contains("[1] (policy.md)")
                .contains("Question: Does an MRI need approval?");
    }

    @Test
    void systemPromptTellsModelToSayWhenContextDoesNotAnswer() {
        assertThat(RagPrompt.system(null))
                .contains(RagPrompt.NOT_IN_CONTEXT)
                .doesNotContain(RagPrompt.OFF_TOPIC);
    }

    @Test
    void topicSystemPromptKeepsTheModelOnTopic() {
        assertThat(RagPrompt.system("WWE"))
                .contains("for the topic \"WWE\"")
                .contains("If the question is not about WWE, reply with exactly " + RagPrompt.OFF_TOPIC)
                .contains(RagPrompt.NOT_IN_CONTEXT);
    }

    @Test
    void readsTheModelsVerdict() {
        assertThat(RagPrompt.verdict("Brock Lesnar ended the streak [1].")).isEqualTo(RagPrompt.Verdict.ANSWERED);
        assertThat(RagPrompt.verdict(" OFF_TOPIC.\n")).isEqualTo(RagPrompt.Verdict.OFF_TOPIC);
        assertThat(RagPrompt.verdict("NOT_IN_CONTEXT")).isEqualTo(RagPrompt.Verdict.NOT_IN_CONTEXT);
        assertThat(RagPrompt.verdict("")).isEqualTo(RagPrompt.Verdict.NOT_IN_CONTEXT);
    }

    @Test
    void readsTheTopicCheck() {
        assertThat(RagPrompt.topicCheck("WWE", List.of("royal-rumble-2026.md", "wrestlemania-42.md")))
                .contains("\"WWE\"")
                .contains("royal-rumble-2026.md, wrestlemania-42.md")
                .contains("YES or NO");
        assertThat(RagPrompt.isOnTopic("YES")).isTrue();
        assertThat(RagPrompt.isOnTopic(" yes, it is about wrestling")).isTrue();
        assertThat(RagPrompt.isOnTopic("NO")).isFalse();
        assertThat(RagPrompt.isOnTopic(null)).isFalse();
    }

    @Test
    void outOfContextAnswerNamesTheTopicAndOffersNoWebSearch() {
        RagAnswer answer = RagAnswer.outOfContext("WWE");

        assertThat(answer.status()).isEqualTo(RagAnswer.Status.OUT_OF_CONTEXT);
        assertThat(answer.webSearchAvailable()).isFalse();
        assertThat(answer.answer()).contains("out of context for the topic \"WWE\"");
        assertThat(answer.sources()).isEmpty();
    }

    @Test
    void notInDocumentsOffersWebSearchOnlyWhenEnabled() {
        assertThat(RagAnswer.notInDocuments("WWE", true).webSearchAvailable()).isTrue();
        assertThat(RagAnswer.notInDocuments("WWE", false).webSearchAvailable()).isFalse();
        assertThat(RagAnswer.notInDocuments("WWE", true).status()).isEqualTo(RagAnswer.Status.NOT_IN_DOCUMENTS);
    }
}
