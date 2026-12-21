# Local RAG — private answers from your own documents

A single-user desktop app for macOS and Windows. Upload documents into topics, then ask questions answered **only from those documents**, with the sources cited.

<img src="docs/screenshots/ask-page.png" width="640" alt="Asking the WWE topic who ended The Undertaker's WrestleMania streak: the answer cites four source documents with match scores">

**Your documents and questions stay on your computer.** The app only listens on `127.0.0.1`, the AI models run locally in [Ollama](https://ollama.com), and documents are indexed in a folder on your disk. No accounts, no cloud, no telemetry. The only downloads are the app itself and the AI models (once, through Ollama). See [Security and privacy](#security-and-privacy).

> **Answers can be wrong.** A small local model can misread or miss things. Always check the cited sources, and don't rely on it alone for legal, medical or financial decisions. The software is provided as is, without warranty (see [LICENSE](LICENSE)).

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
| Vector index on disk (Lucene HNSW, topic filters, deletes erased immediately) | `LuceneVectorStore` (unit tested) |
| Retrieve + answer, out-of-context checks | `RagService` |
| The grounded prompt | `RagPrompt` (unit tested) |
| Topics and documents | `TopicService` |
| Ollama / model check for the setup banner | `StatusService` |
| Browser + tray icon when installed | `DesktopLauncher` |
| Data folder per platform | `AppPaths` |
| Blocks requests from other websites (DNS rebinding, cross-site) | `LocalOnlyFilter` (unit tested) |
| REST API | `RagController` |

Where data lives:

| OS | Folder |
| --- | --- |
| Windows | `%LOCALAPPDATA%\LocalRAG` |
| macOS | `~/Library/Application Support/LocalRAG` |
| Linux | `~/.local-rag` |

It holds `index/` (the Lucene index) and, in the installed app, `local-rag.log`. Deleting the folder resets the app.

## For users: install and run

> **Platform status:** a ready-made installer is published for **macOS on Apple Silicon** (M1 or newer) on the [Releases](https://github.com/yuviyashu/local-rag/releases) page. Intel Macs and Windows: build the installer yourself (see [Build the installers](#build-the-installers)). Windows is **experimental**: the script and code are written for it but haven't been tested on a Windows machine yet. Reports are welcome.

1. **Install Ollama** from [ollama.com/download](https://ollama.com/download) and start it.
2. **Download the models once** (in a terminal or PowerShell):
   ```bash
   ollama pull llama3.2
   ollama pull nomic-embed-text
   ```
   This is the only download. The app shows these steps itself if they're missing.
3. **Install Local RAG**: open `Local RAG-1.0.0.dmg` and drag the app to Applications (macOS), or run `Local RAG-1.0.0.msi` (Windows, no admin rights needed). Only use installers from this repository's [Releases](https://github.com/yuviyashu/local-rag/releases) page or ones you built yourself. Copies from elsewhere may have been modified. The installers aren't code-signed yet, so the first launch shows a warning: on macOS right-click the app → **Open**, on Windows choose **More info → Run anyway**.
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

`jpackage` builds an installer for the OS **and CPU** it runs on, with its own Java runtime inside (users don't need Java). Build each one on that kind of machine: a `.dmg` built on Apple Silicon only runs on Apple Silicon, so build on an Intel Mac for Intel.

```bash
./packaging/build-mac.sh                          # → target/installer/Local RAG-1.0.0.dmg (~150 MB)
```

```powershell
.\packaging\build-windows.ps1                     # → target\installer\Local RAG-1.0.0.msi
.\packaging\build-windows.ps1 -AppImage           # → portable zip, no WiX needed
```

The `.msi` needs the [WiX Toolset 3.x](https://github.com/wixtoolset/wix3/releases) on `PATH` (JDK 21's `jpackage` uses WiX 3). Set `APP_VERSION` / `-AppVersion` for new releases. Keep `--win-upgrade-uuid` unchanged so a new `.msi` replaces the old one.

**Before giving installers to other people:** unsigned apps trigger warnings: macOS Gatekeeper ("can't be opened") and Windows SmartScreen. Signing needs an Apple Developer ID (then notarize the `.dmg`) and a Windows code-signing certificate. Without them, users must right-click → Open (macOS) or "More info → Run anyway" (Windows).

## Security and privacy

What stays on your computer: your documents, their text and embeddings, your questions and the answers. The app makes no network calls of its own except to Ollama on `127.0.0.1`.

How the app protects that:

| Risk | Protection |
| --- | --- |
| Other computers on your network | The app listens on `127.0.0.1` only. |
| A website in your browser calling the app (DNS rebinding, cross-site uploads/deletes) | `LocalOnlyFilter` rejects requests addressed to non-local host names, and requests that change data unless they come from the app's own page. Local tools like `curl` (no `Origin` header) still work. |
| Deleted documents lingering in the index | Deleting (or replacing) a document rewrites the affected index files immediately, so its text is no longer in the index. |
| Web search sending questions out | Off by default. If enabled, the app asks before every search, and only the question is sent, never documents. |

What it doesn't protect, and what to do:

- **The index isn't encrypted.** It stores the full text of your documents in the data folder. Turn on full-disk encryption (FileVault on macOS, BitLocker on Windows), which also covers your original files.
- **Deleting isn't a secure wipe of the disk.** The index files are rewritten, but SSDs can keep old blocks until they're reused; full-disk encryption covers that too.
- **Other programs running as you** can read the data folder and call the app on `127.0.0.1`, like any other app's data.
- **The log file** (`local-rag.log`) records file names and topic names, not document text or questions.
- **Ollama** is a separate program with its own network behaviour (model downloads, its own update checks). See [Ollama's docs](https://github.com/ollama/ollama).
- **File parsing:** uploaded files are read by Apache Tika. Only upload files you trust, and keep the app updated; dependency updates are tracked with Dependabot.

**Found a security problem?** Please report it privately through this repository's **Security → Report a vulnerability** tab rather than a public issue.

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

Requests that change data from a web page other than the app itself get `403`, as do requests to a non-local host name (see [Security and privacy](#security-and-privacy)).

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

- **Scanned PDFs and images** have no text to read; they're rejected with a clear message (no OCR). So are files with almost no text.
- **One question at a time** is the design: it's a single-user app, and Ollama answers one prompt at a time per model.
- **Answer quality** is limited by the 3B model; use a bigger one when the machine has the RAM.
- **Capacity:** the Lucene index comfortably handles hundreds of thousands of chunks (≈ 1.5 pages per chunk), far beyond typical personal document sets.

## What I'd add next

- [ ] Reranking the top 10 chunks before keeping the best 4, and hybrid keyword + vector search (Lucene already indexes the text)
- [ ] Chat memory for follow-up questions
- [ ] OCR for scanned PDFs (Tesseract)
- [ ] Choose the model in the UI based on the machine's RAM
- [ ] Signed and notarized installers, and a CI job that builds both and publishes them as Releases

## Troubleshooting

- **"One-time setup needed" banner:** Ollama isn't running or a model is missing; follow the steps it shows.
- **Port 8765 in use:** another program uses it; start with `--server.port=...` (the installed app expects 8765).
- **Installed app logs:** `local-rag.log` in the data folder.
- **Start from scratch:** quit the app and delete the data folder.
- **`403 Requests must come from Local RAG itself`:** the request came from another website or used a non-local host name. Use the app's own page (`http://127.0.0.1:8765`), or `curl` without an `Origin` header.

## Support

This is a personal project, maintained on a best-effort basis. Bug reports and pull requests are welcome through GitHub issues; there's no guaranteed response time.

## License

The code is under the [MIT License](LICENSE). The app uses, but doesn't include, AI models you download through Ollama; they have their own licenses:

- `llama3.2`: [Llama 3.2 Community License](https://www.llama.com/llama3_2/license/) and its acceptable use policy
- `nomic-embed-text`: [Apache 2.0](https://huggingface.co/nomic-ai/nomic-embed-text-v1.5)
- Ollama itself: [MIT](https://github.com/ollama/ollama/blob/main/LICENSE)

Bundled libraries (Spring, Apache Lucene, Apache Tika, React) are under their own open-source licenses, mostly Apache 2.0 and MIT.
