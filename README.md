# Local RAG — private answers from your own documents

A single-user desktop app for Windows and macOS. Upload documents into topics, then ask questions answered **only from those documents**, with the sources cited. Everything runs on your computer: the app only listens on `127.0.0.1`, the AI models run in Ollama locally, and documents are indexed in a folder on your disk. No accounts, no cloud, nothing sent to the internet.

Built with Java 21, Spring Boot 4.2, Spring AI 2.1, Apache Lucene (vector index), Apache Tika (file reading) and Ollama (`llama3.2` for answers, `nomic-embed-text` for embeddings). The UI is a separate React project in [`ui/`](ui), bundled into the app at build time.

## The idea in one story

Think of an open-book exam with a librarian:

1. **Ingest (once).** The librarian cuts every book into index cards (chunks) and files each card by *meaning*, not by title. The "meaning address" of a card is its embedding vector.
2. **Retrieve (every question).** You ask a question. The librarian turns it into the same kind of meaning address and pulls the 4 closest cards, only from the shelf (topic) you picked.
3. **Generate.** The expert (the LLM) answers using only those 4 cards and says which cards it used. If the cards don't cover it, the expert says so instead of guessing.

## Architecture

```mermaid
flowchart LR
    subgraph App["Local RAG (one Java process, 127.0.0.1:8765)"]
        UI[React UI<br/>Ask + Documents pages]
        subgraph Ingest["Ingest (per document)"]
            A[PDF / Word / Excel / MD / ...] --> B[Tika, shared parser]
            B --> C[~800-token chunks<br/>tagged topic + file name]
        end
        C --> E[(Lucene index on disk<br/>HNSW vectors + metadata)]
        subgraph Ask["Ask (per question)"]
            Q[Question + topic] --> G[Vector search in that topic<br/>top-K = 4]
            G --> H[Prompt = rules + numbered chunks + question]
        end
        E --> G
    end
    C -. embeddings .-> O[Ollama on this machine<br/>nomic-embed-text · llama3.2]
    G -. embedding .-> O
    H -. answer .-> O
```

| Piece | Code |
| --- | --- |
| Read files (one shared Tika parser, ~ms per file) | `DocumentTextReader` |
| Chunk, tag, replace/delete documents | `IngestionService` |
| Vector index on disk (Lucene HNSW, topic filters) | `LuceneVectorStore` (unit tested) |
| Retrieve + answer, out-of-context checks | `RagService` |
| The grounded prompt | `RagPrompt` (unit tested) |
| Topics and documents | `TopicService` |
| Ollama / model check for the setup banner | `StatusService` |
| Browser + tray icon when installed | `DesktopLauncher` |
| Data folder per platform | `AppPaths` |
| REST API | `RagController` |

Where data lives:

| OS | Folder |
| --- | --- |
| Windows | `%LOCALAPPDATA%\LocalRAG` |
| macOS | `~/Library/Application Support/LocalRAG` |
| Linux | `~/.local-rag` |

It holds `index/` (the Lucene index) and, in the installed app, `local-rag.log`. Deleting the folder resets the app.

## For users: install and run

1. **Install Ollama** from [ollama.com/download](https://ollama.com/download) and start it.
2. **Download the models once** (in a terminal or PowerShell):
   ```bash
   ollama pull llama3.2
   ollama pull nomic-embed-text
   ```
   This is the only download. The app shows these steps itself if they're missing.
3. **Install Local RAG**: open `Local RAG-1.0.0.dmg` and drag the app to Applications (macOS), or run `Local RAG-1.0.0.msi` (Windows, no admin rights needed).
4. **Start Local RAG.** It opens in your browser at `http://127.0.0.1:8765`. A tray icon (Windows) or menu bar icon (macOS) lets you reopen it or **Quit**. Starting it again while it's running just reopens the page.
5. **Documents page:** type a topic (new or existing), drop in files, upload. **Ask page:** pick a topic and ask.

Which model to use depends on the machine's memory:

| RAM | Model (`spring.ai.ollama.chat.options.model`) |
| --- | --- |
| 8 GB | `llama3.2` (default, 3B) |
| 16 GB | `llama3.1:8b`: noticeably better answers |
| 24 GB+ | a ~14B model |

## For developers

**Prerequisites:** JDK 21+, Maven, Node/npm, and Ollama with the two models.

Run the backend and the UI separately while developing:

```bash
mvn spring-boot:run                       # API on http://127.0.0.1:8765
cd ui && npm install && npm run dev        # UI on http://localhost:5173, proxies /api to 8765
```

Or build the single app with the UI inside and run it:

```bash
(cd ui && npm ci && npm run build)
mvn clean package                         # always clean, so old UI files aren't bundled
java --add-modules jdk.incubator.vector -jar target/local-rag-poc-0.1.0.jar
```

Add `--rag.desktop.enabled=true` to get the installed behaviour (opens the browser, tray icon, log file).

### Build the installers

`jpackage` builds an installer for the OS it runs on, with its own Java runtime inside (users don't need Java). Build each one on that OS:

```bash
./packaging/build-mac.sh                          # → target/installer/Local RAG-1.0.0.dmg (~150 MB)
```

```powershell
.\packaging\build-windows.ps1                     # → target\installer\Local RAG-1.0.0.msi
.\packaging\build-windows.ps1 -AppImage           # → portable zip, no WiX needed
```

The `.msi` needs the [WiX Toolset 3.x](https://github.com/wixtoolset/wix3/releases) on `PATH` (JDK 21's `jpackage` uses WiX 3). Set `APP_VERSION` / `-AppVersion` for new releases. Keep `--win-upgrade-uuid` unchanged so a new `.msi` replaces the old one.

**Before giving installers to other people:** unsigned apps trigger warnings: macOS Gatekeeper ("can't be opened") and Windows SmartScreen. Signing needs an Apple Developer ID (then notarize the `.dmg`) and a Windows code-signing certificate. Without them, users must right-click → Open (macOS) or "More info → Run anyway" (Windows).

## API

| Endpoint | What it does |
| --- | --- |
| `GET /api/status` | `{ready, ollamaRunning, missingModels, ...}` for the setup banner |
| `GET /api/topics` | Topics with document and chunk counts |
| `GET /api/documents?topic=T` | Documents in a topic |
| `POST /api/ingest` (multipart `file`, `topic`) | Add a file to a topic; same file name in the same topic replaces it. A file with no text (e.g. a scanned PDF) returns 422 with `{error}` |
| `DELETE /api/documents?topic=T&name=N` | Delete one document; without `name`, the whole topic |
| `POST /api/ask` `{question, topic}` | Answer from that topic's documents |
| `POST /api/ask/web` `{question, topic}` | Web search answer. Off by default (403); see below |

```bash
B=http://127.0.0.1:8765
curl -F "file=@contract.pdf" -F "topic=Contracts" $B/api/ingest
curl -s -X POST $B/api/ask -H "Content-Type: application/json" \
  -d '{"question": "When does the contract end?", "topic": "Contracts"}'
```

Each answer has a `status`:

| `status` | Meaning |
| --- | --- |
| `ANSWERED` | Answered from the topic's documents |
| `OUT_OF_CONTEXT` | The question isn't about the topic |
| `NOT_IN_DOCUMENTS` | On topic, but the documents don't cover it |
| `ANSWERED_FROM_WEB` / `NOT_FOUND_ON_WEB` | Only with web search enabled |

To tell `OUT_OF_CONTEXT` from `NOT_IN_DOCUMENTS`, the app checks whether the closest chunk across *all* topics belongs to the chosen topic, and otherwise asks the model a yes/no question with the topic's document names as hints.

## Settings (`application.yml`)

| Setting | Default | What it changes |
| --- | --- | --- |
| `server.address` / `server.port` | `127.0.0.1` / `8765` | Keep the address local: anything else exposes your documents to the network |
| `rag.data-dir` | platform folder | Where the index is stored |
| `rag.top-k` | `4` | More chunks = more context, slower and noisier answers |
| `rag.similarity-threshold` | `0.5` | Higher = only very close chunks |
| `spring.ai.ollama.chat.options.model` | `llama3.2` | See the RAM table above |
| `spring.ai.ollama.chat.options.num-ctx` | `8192` | Ollama's default (4096) is too tight for 4 chunks + answer |
| `spring.ai.ollama.init.pull-model-strategy` | `never` | The app never downloads models; the UI shows the `ollama pull` steps |
| `rag.web-search.enabled` | `false` | See below |

### Optional: web search (off by default)

For people who accept sending *questions* (never documents) to the internet, web search can be turned on: when a question is on topic but not in the documents, the UI asks first, and only after consent searches a self-hosted [SearXNG](https://github.com/searxng/searxng), reads the top 3 pages and answers with links. Nothing from the web is saved. To try it:

```bash
podman run -d --name searxng -p 127.0.0.1:8888:8080 -e SEARXNG_SECRET="$(openssl rand -hex 32)" \
  -v "$PWD/searxng/settings.yml:/etc/searxng/settings.yml:ro" docker.io/searxng/searxng:latest
mvn spring-boot:run -Dspring-boot.run.arguments=--rag.web-search.enabled=true
```

## Limits

- **Scanned PDFs and images** have no text to read; they're rejected with a clear message (no OCR).
- **One question at a time** is the design: it's a single-user app, and Ollama answers one prompt at a time per model.
- **Answer quality** is limited by the 3B model; use a bigger one when the machine has the RAM.
- **Capacity:** the Lucene index comfortably handles hundreds of thousands of chunks (≈ 1.5 pages per chunk), far beyond typical personal document sets.

## What I'd add next

- [ ] Reranking the top 10 chunks before keeping the best 4, and hybrid keyword + vector search (Lucene already indexes the text)
- [ ] Chat memory for follow-up questions
- [ ] OCR for scanned PDFs (Tesseract)
- [ ] Choose the model in the UI based on the machine's RAM
- [ ] Signed installers and a CI job that builds both

## Troubleshooting

- **"One-time setup needed" banner:** Ollama isn't running or a model is missing; follow the steps it shows.
- **Port 8765 in use:** another program uses it; start with `--server.port=...` (the installed app expects 8765).
- **Installed app logs:** `local-rag.log` in the data folder.
- **Start from scratch:** quit the app and delete the data folder.
