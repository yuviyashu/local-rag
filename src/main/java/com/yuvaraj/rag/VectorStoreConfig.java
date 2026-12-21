package com.yuvaraj.rag;

import java.io.IOException;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class VectorStoreConfig {

    private static final Logger log = LoggerFactory.getLogger(VectorStoreConfig.class);

    @Bean(destroyMethod = "close")
    public LuceneVectorStore vectorStore(EmbeddingModel embeddingModel,
                                         @Value("${rag.data-dir:}") String dataDir) throws IOException {
        Path index = AppPaths.dataDir(dataDir).resolve("index");
        log.info("Vector index: {}", index);
        return new LuceneVectorStore(index, embeddingModel);
    }
}
