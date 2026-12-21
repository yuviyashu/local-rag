package com.yuvaraj.rag;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class RagController {

    private final IngestionService ingestionService;
    private final RagService ragService;
    private final TopicService topicService;
    private final WebSearchService webSearch;
    private final StatusService statusService;

    public RagController(IngestionService ingestionService, RagService ragService, TopicService topicService,
                         WebSearchService webSearch, StatusService statusService) {
        this.ingestionService = ingestionService;
        this.ragService = ragService;
        this.topicService = topicService;
        this.webSearch = webSearch;
        this.statusService = statusService;
    }

    /** topic is optional; without it every document is searched. */
    public record AskRequest(String question, String topic) {
    }

    /** Is Ollama running with the needed models? The UI shows setup steps when it isn't. */
    @GetMapping("/status")
    public StatusService.Status status() {
        return statusService.status();
    }

    @GetMapping("/topics")
    public List<TopicService.Topic> topics() {
        return topicService.topics();
    }

    @GetMapping("/documents")
    public List<TopicService.DocumentInfo> documents(@RequestParam("topic") String topic) {
        return topicService.documents(topic);
    }

    /** Deletes one document (with name) or a whole topic (without name). */
    @DeleteMapping("/documents")
    public ResponseEntity<Void> delete(@RequestParam("topic") String topic,
                                       @RequestParam(value = "name", required = false) String name) {
        if (isBlank(topic)) {
            return ResponseEntity.badRequest().build();
        }
        if (isBlank(name)) {
            ingestionService.deleteTopic(topic);
        } else {
            ingestionService.deleteDocument(topic, name);
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * Upload a file into a topic: curl -F "file=@my.pdf" -F "topic=Healthcare" localhost:8765/api/ingest
     * A file with the same name in the same topic is replaced.
     */
    @PostMapping("/ingest")
    public ResponseEntity<Map<String, Object>> ingest(@RequestParam("file") MultipartFile file,
                                                      @RequestParam("topic") String topic) {
        if (isBlank(topic) || file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        int chunks = ingestionService.ingest(file.getResource(), file.getOriginalFilename(), topic.strip());
        return ResponseEntity.ok(Map.of(
                "document", String.valueOf(file.getOriginalFilename()), "topic", topic.strip(), "chunks", chunks));
    }

    @PostMapping("/ask")
    public ResponseEntity<RagAnswer> ask(@RequestBody AskRequest request) {
        if (request == null || isBlank(request.question())) {
            return ResponseEntity.badRequest().build();
        }
        String topic = isBlank(request.topic()) ? null : request.topic().strip();
        return ResponseEntity.ok(ragService.ask(request.question(), topic));
    }

    /**
     * Answers from the web. The UI calls this only after the user agreed to a web search,
     * so the question never leaves the machine without consent.
     */
    @PostMapping("/ask/web")
    public ResponseEntity<RagAnswer> askWeb(@RequestBody AskRequest request) {
        if (!webSearch.isEnabled()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (request == null || isBlank(request.question())) {
            return ResponseEntity.badRequest().build();
        }
        String topic = isBlank(request.topic()) ? null : request.topic().strip();
        return ResponseEntity.ok(ragService.askWeb(request.question(), topic));
    }

    /** Unreadable or empty uploads: tell the user why instead of a bare 500. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badFile(IllegalArgumentException e) {
        return ResponseEntity.unprocessableContent().body(Map.of("error", e.getMessage()));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
