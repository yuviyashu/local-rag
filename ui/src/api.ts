// Types and calls for the local-rag-poc REST API (RagController).

export interface Source {
  document: string
  score: number | null
  preview: string
  /** Set for web sources. */
  url: string | null
}

export type AnswerStatus =
  | 'ANSWERED'
  | 'ANSWERED_FROM_WEB'
  | 'OUT_OF_CONTEXT'
  | 'NOT_IN_DOCUMENTS'
  | 'NOT_FOUND_ON_WEB'

export interface RagAnswer {
  answer: string
  topic: string | null
  status: AnswerStatus
  /** True when the documents don't cover an on-topic question; the UI may then ask to search the web. */
  webSearchAvailable: boolean
  sources: Source[]
}

export interface Topic {
  name: string
  documents: number
  chunks: number
}

export interface DocumentInfo {
  name: string
  chunks: number
}

export interface Status {
  ollamaRunning: boolean
  missingModels: string[]
  chatModel: string
  webSearchEnabled: boolean
  dataDir: string
  ready: boolean
}

/** File types the backend can read (Apache Tika). */
export const ACCEPTED_FILES = '.pdf,.docx,.doc,.pptx,.xlsx,.odt,.rtf,.md,.txt,.csv,.html,.htm'

async function request(path: string, init?: RequestInit): Promise<Response> {
  const res = await fetch(path, init)
  if (!res.ok) {
    // The backend explains some failures, e.g. a scanned PDF with no text: {"error": "..."}
    const body = await res.json().catch(() => null)
    throw new Error(body?.error ?? `${res.status} ${res.statusText || 'request failed'}`)
  }
  return res
}

async function get<T>(path: string): Promise<T> {
  return (await request(path)).json() as Promise<T>
}

async function post<T>(path: string, body?: BodyInit, json = false): Promise<T> {
  const res = await request(path, {
    method: 'POST',
    headers: json ? { 'Content-Type': 'application/json' } : undefined,
    body,
  })
  return res.json() as Promise<T>
}

export function status(): Promise<Status> {
  return get('/api/status')
}

export function topics(): Promise<Topic[]> {
  return get('/api/topics')
}

export function documents(topic: string): Promise<DocumentInfo[]> {
  return get(`/api/documents?topic=${encodeURIComponent(topic)}`)
}

export async function deleteDocument(topic: string, name: string): Promise<void> {
  await request(`/api/documents?topic=${encodeURIComponent(topic)}&name=${encodeURIComponent(name)}`, {
    method: 'DELETE',
  })
}

export async function deleteTopic(topic: string): Promise<void> {
  await request(`/api/documents?topic=${encodeURIComponent(topic)}`, { method: 'DELETE' })
}

/** Answers only from the given topic's documents. Never touches the web. */
export function ask(question: string, topic: string): Promise<RagAnswer> {
  return post('/api/ask', JSON.stringify({ question, topic }), true)
}

/** Searches the web. Call this only after the user agreed to a web search. */
export function askWeb(question: string, topic: string): Promise<RagAnswer> {
  return post('/api/ask/web', JSON.stringify({ question, topic }), true)
}

/** Adds a file to a topic; a file with the same name in that topic is replaced. */
export function ingestFile(
  file: File,
  topic: string,
): Promise<{ document: string; topic: string; chunks: number }> {
  const form = new FormData()
  form.append('file', file)
  form.append('topic', topic)
  return post('/api/ingest', form)
}
