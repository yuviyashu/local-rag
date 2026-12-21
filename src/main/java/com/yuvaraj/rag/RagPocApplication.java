package com.yuvaraj.rag;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

@SpringBootApplication
public class RagPocApplication {

    static final int DEFAULT_PORT = 8765;

    public static void main(String[] args) {
        boolean desktop = Arrays.asList(args).contains("--rag.desktop.enabled=true");
        SpringApplicationBuilder app = new SpringApplicationBuilder(RagPocApplication.class).headless(!desktop);

        if (desktop) {
            // Launched from the installed app: if it's already running, just show it again
            String url = "http://127.0.0.1:" + DEFAULT_PORT;
            if (isRunning(url)) {
                DesktopLauncher.openBrowser(url);
                return;
            }
            app.properties("logging.file.name=" + AppPaths.defaultDataDir().resolve("local-rag.log"));
        }
        app.run(args);
    }

    private static boolean isRunning(String url) {
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build()) {
            HttpResponse<Void> response = http.send(
                    HttpRequest.newBuilder(URI.create(url + "/api/topics")).timeout(Duration.ofSeconds(2)).build(),
                    HttpResponse.BodyHandlers.discarding());
            return response.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }
}
