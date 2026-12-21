package com.yuvaraj.rag;

import java.nio.file.Path;

/** Where the app keeps its data on each platform (the Lucene index and the log file). */
public final class AppPaths {

    private static final String APP = "LocalRAG";

    private AppPaths() {
    }

    /**
     * Windows: %LOCALAPPDATA%\LocalRAG
     * macOS:   ~/Library/Application Support/LocalRAG
     * Other:   ~/.local-rag
     */
    public static Path defaultDataDir() {
        String os = System.getProperty("os.name", "").toLowerCase();
        Path home = Path.of(System.getProperty("user.home"));
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            return (localAppData != null ? Path.of(localAppData) : home.resolve("AppData").resolve("Local")).resolve(APP);
        }
        if (os.contains("mac")) {
            return home.resolve("Library").resolve("Application Support").resolve(APP);
        }
        return home.resolve(".local-rag");
    }

    /** rag.data-dir if set, otherwise the platform default. */
    public static Path dataDir(String configured) {
        return configured == null || configured.isBlank() ? defaultDataDir() : Path.of(configured);
    }
}
