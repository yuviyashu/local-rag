package com.yuvaraj.rag;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Searches the web through a self-hosted SearXNG instance and downloads the top pages as plain text.
 * Only {@link RagService#askWeb} calls this, and only after the user agreed to a web search.
 */
@Service
public class WebSearchService {

    private static final Logger log = LoggerFactory.getLogger(WebSearchService.class);
    private static final int MAX_PAGE_CHARS = 20_000;

    public record Result(String title, String url, String content) {
    }

    /** One downloaded web page (text = page text, or the search snippet if the download failed). */
    public record Page(String title, String url, String text) {
    }

    private record SearxResponse(List<Result> results) {
    }

    private final boolean enabled;
    private final int maxPages;
    private final RestClient searxng;
    private final RestClient pages;

    public WebSearchService(RestClient.Builder builder,
                            @Value("${rag.web-search.enabled:false}") boolean enabled,
                            @Value("${rag.web-search.searxng-url:http://localhost:8888}") String searxngUrl,
                            @Value("${rag.web-search.max-pages:3}") int maxPages) {
        this.enabled = enabled;
        this.maxPages = maxPages;

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(Duration.ofSeconds(10));

        this.searxng = builder.clone().baseUrl(searxngUrl).requestFactory(requestFactory).build();
        this.pages = builder.clone().requestFactory(requestFactory)
                .defaultHeader("User-Agent", "Mozilla/5.0 (local-rag-poc)")
                .build();
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Searches, then downloads the top pages in parallel. Failed downloads fall back to the search snippet. */
    public List<Page> search(String query) {
        SearxResponse response = searxng.get()
                .uri(uri -> uri.path("/search").queryParam("q", query).queryParam("format", "json").build())
                .retrieve()
                .body(SearxResponse.class);
        List<Result> results = response == null || response.results() == null ? List.of() : response.results();
        List<Result> top = results.stream().filter(r -> r.url() != null).limit(maxPages).toList();
        log.debug("Web search '{}' -> {} results, reading {}", query, results.size(), top.size());

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Page>> futures = top.stream().map(r -> executor.submit(() -> download(r))).toList();
            List<Page> downloaded = new ArrayList<>();
            for (Future<Page> future : futures) {
                try {
                    downloaded.add(future.get());
                } catch (Exception e) {
                    log.debug("Skipping page: {}", e.getMessage());
                }
            }
            return downloaded;
        }
    }

    private Page download(Result result) {
        String snippet = result.content() == null ? "" : result.content();
        try {
            byte[] body = pages.get().uri(result.url()).retrieve().body(byte[].class);
            String text = new TikaDocumentReader(new ByteArrayResource(body)).get().stream()
                    .map(Document::getText)
                    .reduce("", (a, b) -> a + "\n" + b)
                    .replaceAll("\\s+", " ")
                    .strip();
            if (text.length() > MAX_PAGE_CHARS) {
                text = text.substring(0, MAX_PAGE_CHARS);
            }
            return new Page(result.title(), result.url(), text.isBlank() ? snippet : text);
        } catch (Exception e) {
            log.debug("Couldn't download {}: {}", result.url(), e.getMessage());
            return new Page(result.title(), result.url(), snippet);
        }
    }
}
