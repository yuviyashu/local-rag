package com.yuvaraj.rag;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Checks that the local Ollama is running and has the models this app needs, so the UI can show
 * setup steps instead of failing on the first question. The app never downloads models itself.
 */
@Service
public class StatusService {

    /** ready = Ollama is running and has every model; the UI shows setup steps until then. */
    public record Status(boolean ready, boolean ollamaRunning, List<String> missingModels, String chatModel,
                         boolean webSearchEnabled, String dataDir) {

        static Status of(boolean ollamaRunning, List<String> missingModels, String chatModel,
                         boolean webSearchEnabled, String dataDir) {
            return new Status(ollamaRunning && missingModels.isEmpty(), ollamaRunning, missingModels, chatModel,
                    webSearchEnabled, dataDir);
        }
    }

    private record Tags(List<Model> models) {
    }

    private record Model(String name) {
    }

    private final RestClient ollama;
    private final String chatModel;
    private final String embeddingModel;
    private final boolean webSearchEnabled;
    private final String dataDir;

    public StatusService(RestClient.Builder builder,
                         @Value("${spring.ai.ollama.base-url}") String baseUrl,
                         @Value("${spring.ai.ollama.chat.options.model}") String chatModel,
                         @Value("${spring.ai.ollama.embedding.options.model}") String embeddingModel,
                         @Value("${rag.web-search.enabled:false}") boolean webSearchEnabled,
                         @Value("${rag.data-dir:}") String dataDir) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.ollama = builder.clone().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
        this.webSearchEnabled = webSearchEnabled;
        this.dataDir = AppPaths.dataDir(dataDir).toString();
    }

    public Status status() {
        List<String> installed;
        try {
            Tags tags = ollama.get().uri("/api/tags").retrieve().body(Tags.class);
            installed = tags == null || tags.models() == null
                    ? List.of()
                    : tags.models().stream().map(Model::name).toList();
        } catch (Exception e) {
            return Status.of(false, List.of(chatModel, embeddingModel), chatModel, webSearchEnabled, dataDir);
        }
        List<String> missing = List.of(chatModel, embeddingModel).stream()
                .filter(model -> !isInstalled(model, installed))
                .toList();
        return Status.of(true, missing, chatModel, webSearchEnabled, dataDir);
    }

    /** "llama3.2" matches "llama3.2:latest"; "llama3.1:8b" must match exactly. */
    static boolean isInstalled(String model, List<String> installed) {
        String wanted = model.contains(":") ? model : model + ":latest";
        return installed.contains(wanted) || installed.contains(model);
    }
}
