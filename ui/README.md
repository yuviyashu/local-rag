# Local RAG UI

React + Vite + TypeScript front end for [Local RAG](../README.md): pick a topic, ask questions answered only from that topic's documents, read cited sources, and upload files into a topic. Each topic keeps its own conversation, and questions outside the topic are marked **Out of context**. When an on-topic question isn't in the documents, the UI asks before searching the web: **Search the web**, **Always for this session** (forgotten on reload) or **No thanks**.

## Pages

- **Ask:** pick a topic and ask; answers cite their sources. Questions outside the topic are marked **Out of context**; on-topic questions the documents don't cover are marked **Not in documents**. If the backend has web search enabled (off by default), the UI asks for consent before searching: **Search the web**, **Always for this session** (forgotten on reload) or **No thanks**.
- **Documents:** type a topic (pick an existing one or type a new name), drop or choose one or more files, upload. Lists every topic's documents with delete buttons. Uploading a file with the same name into the same topic replaces it.
- A **setup banner** appears until Ollama is running with the needed models, with the exact `ollama pull` commands.

## Run

In development, start the backend (`mvn spring-boot:run` in the repo root), then:

```bash
npm install
npm run dev        # http://localhost:5173
```

The Vite dev server proxies `/api/*` to the backend on `http://127.0.0.1:8765` (see `vite.config.ts`), so the browser talks to one origin and the backend needs no CORS setup. The backend only accepts changes from its own page, so the proxy presents requests from this dev page as coming from the app; requests from any other site are passed on unchanged and rejected.

For the installed app, `npm run build` output (`dist/`) is bundled into the backend jar and served at `http://127.0.0.1:8765`; see the backend README's installer section.

## APIs used

All calls live in `src/api.ts`:

| UI action | Endpoint |
| --- | --- |
| Setup banner | `GET /api/status` |
| List topics | `GET /api/topics` |
| List / delete documents | `GET /api/documents?topic=`, `DELETE /api/documents?topic=[&name=]` |
| Upload to topic | `POST /api/ingest` (multipart `file` + `topic`) |
| Ask a question | `POST /api/ask` with `{question, topic}` → `{answer, topic, status, webSearchAvailable, sources[]}` |
| Search the web (after consent only) | `POST /api/ask/web` with `{question, topic}` |

Citations like `[1]` in an answer refer to the numbered sources listed under it.
