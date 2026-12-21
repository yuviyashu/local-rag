package com.yuvaraj.rag;

import java.io.IOException;
import java.util.List;

import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.ai.document.Document;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Extracts plain text from PDF, Word, PowerPoint, Excel, HTML, Markdown, ... with Apache Tika.
 *
 * Spring AI's TikaDocumentReader builds a new Tika parser for every file, which costs about 2 seconds;
 * one shared parser (thread-safe) reads a typical file in milliseconds.
 */
@Component
public class DocumentTextReader {

    /** Thrown when a file has no extractable text, e.g. a scanned PDF (images only, no OCR here). */
    public static class NoTextException extends IllegalArgumentException {
        public NoTextException(String name) {
            super("No text found in " + name + ". Is it a scanned document? Only files with selectable text are supported.");
        }
    }

    private final AutoDetectParser parser = new AutoDetectParser();

    public List<Document> read(Resource resource, String name) {
        BodyContentHandler text = new BodyContentHandler(-1);
        try (TikaInputStream in = TikaInputStream.get(resource.getInputStream())) {
            parser.parse(in, text, new Metadata(), new ParseContext());
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't read " + name + ": " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalArgumentException("Couldn't read " + name + " (unsupported or damaged file): "
                    + e.getMessage(), e);
        }
        String content = text.toString().strip();
        if (content.isEmpty()) {
            throw new NoTextException(name);
        }
        return List.of(new Document(content));
    }
}
