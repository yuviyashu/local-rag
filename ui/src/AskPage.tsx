import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { ask, askWeb, type AnswerStatus, type RagAnswer, type Topic } from './api'

interface Turn {
  id: number
  question: string
  result?: RagAnswer
  error?: string
  /** Web search for this question: only ever started by the user's click (or their "always" choice). */
  web?: 'searching' | 'declined'
  webResult?: RagAnswer
  webError?: string
}

const BADGES: Partial<Record<AnswerStatus, string>> = {
  OUT_OF_CONTEXT: 'Out of context',
  NOT_IN_DOCUMENTS: 'Not in documents',
  ANSWERED_FROM_WEB: 'From the web',
  NOT_FOUND_ON_WEB: 'Not found on the web',
}

function answerClass(result?: RagAnswer) {
  if (!result) return 'answer'
  if (result.status === 'ANSWERED_FROM_WEB') return 'answer web'
  return result.status === 'ANSWERED' ? 'answer' : 'answer out-of-context'
}

function AnswerBody({ result }: { result: RagAnswer }) {
  const badge = BADGES[result.status]
  return (
    <>
      {badge && <span className={result.status === 'ANSWERED_FROM_WEB' ? 'badge web' : 'badge'}>{badge}</span>}
      <AnswerText text={result.answer} />
      <Sources result={result} />
    </>
  )
}

/** Turns "[1]" style citations in the answer into highlighted markers. */
function AnswerText({ text }: { text: string }) {
  const parts = text.split(/(\[\d+\])/g)
  return (
    <p className="answer-text">
      {parts.map((part, i) =>
        /^\[\d+\]$/.test(part) ? (
          <span key={i} className="cite">
            {part.slice(1, -1)}
          </span>
        ) : (
          part
        ),
      )}
    </p>
  )
}

function Sources({ result }: { result: RagAnswer }) {
  if (result.sources.length === 0) return null
  return (
    <details className="sources">
      <summary>{result.sources.length} sources</summary>
      <ol>
        {result.sources.map((s, i) => (
          <li key={i}>
            <div className="source-head">
              <span className="cite">{i + 1}</span>
              {s.url ? (
                <a className="doc" href={s.url} target="_blank" rel="noreferrer">
                  {s.document}
                </a>
              ) : (
                <span className="doc">{s.document}</span>
              )}
              {s.score != null && <span className="score">{s.score.toFixed(2)}</span>}
            </div>
            <p className="preview">{s.preview}</p>
          </li>
        ))}
      </ol>
    </details>
  )
}

interface Props {
  topics: Topic[]
  topic: string | null
  onTopic: (topic: string) => void
  onManageDocuments: () => void
}

export default function AskPage({ topics, topic, onTopic, onManageDocuments }: Props) {
  // One conversation per topic, so switching topics keeps each history
  const [chats, setChats] = useState<Record<string, Turn[]>>({})
  const [question, setQuestion] = useState('')
  const [busy, setBusy] = useState(false)
  // "Always for this session": consent that lasts until the page is reloaded, never stored
  const [alwaysWeb, setAlwaysWeb] = useState(false)
  const nextId = useRef(1)
  const bottom = useRef<HTMLDivElement>(null)

  const turns = topic ? (chats[topic] ?? []) : []

  useEffect(() => {
    bottom.current?.scrollIntoView({ behavior: 'smooth' })
  }, [chats, topic])

  function updateTurn(t: string, id: number, patch: Partial<Turn>) {
    setChats((c) => ({ ...c, [t]: (c[t] ?? []).map((turn) => (turn.id === id ? { ...turn, ...patch } : turn)) }))
  }

  async function submit(text: string) {
    const q = text.trim()
    if (!q || busy || !topic) return
    const t = topic
    const id = nextId.current++
    setChats((c) => ({ ...c, [t]: [...(c[t] ?? []), { id, question: q }] }))
    setQuestion('')
    setBusy(true)
    try {
      const result = await ask(q, t)
      updateTurn(t, id, { result })
      if (result.webSearchAvailable && alwaysWeb) {
        await searchWeb(t, id, q)
      }
    } catch (e) {
      updateTurn(t, id, { error: e instanceof Error ? e.message : String(e) })
    } finally {
      setBusy(false)
    }
  }

  /** Runs only from the consent buttons, or for later questions after "Always for this session". */
  async function searchWeb(t: string, id: number, q: string) {
    updateTurn(t, id, { web: 'searching' })
    try {
      updateTurn(t, id, { webResult: await askWeb(q, t) })
    } catch (e) {
      updateTurn(t, id, { webError: e instanceof Error ? e.message : String(e) })
    }
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    submit(question)
  }

  function onKeyDown(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      submit(question)
    }
  }

  return (
    <>
      <nav className="topics" aria-label="Topics">
        {topics.map((t) => (
          <button
            key={t.name}
            className={t.name === topic ? 'topic active' : 'topic'}
            aria-pressed={t.name === topic}
            onClick={() => onTopic(t.name)}
          >
            {t.name}
            <span className="count">{t.documents}</span>
          </button>
        ))}
      </nav>
      {alwaysWeb && (
        <div className="status">
          Web search is allowed for this session.{' '}
          <button className="link" onClick={() => setAlwaysWeb(false)}>
            Ask me each time
          </button>
        </div>
      )}

      <main>
        {!topic && (
          <div className="empty">
            <p>No documents yet. Add some to a topic first.</p>
            <button className="primary" onClick={onManageDocuments}>
              Upload documents
            </button>
          </div>
        )}
        {topic && turns.length === 0 && (
          <div className="empty">
            <p>
              Asking about <strong>{topic}</strong>. Answers come only from this topic's documents; questions
              outside it are answered as out of context.
            </p>
          </div>
        )}
        {turns.map((turn) => (
          <section key={turn.id} className="turn">
            <div className="question">{turn.question}</div>
            <div className={answerClass(turn.result)}>
              {turn.result ? (
                <>
                  <AnswerBody result={turn.result} />
                  {turn.result.webSearchAvailable && !turn.web && (
                    <div className="consent">
                      <p>
                        <strong>Search the web for this?</strong> Your question is sent to the local SearXNG
                        search engine, which passes it on to public search engines. The top results are
                        downloaded and read to answer. Nothing is added to your documents.
                      </p>
                      <div className="consent-actions">
                        <button className="primary" onClick={() => searchWeb(topic!, turn.id, turn.question)}>
                          Search the web
                        </button>
                        <button
                          onClick={() => {
                            setAlwaysWeb(true)
                            searchWeb(topic!, turn.id, turn.question)
                          }}
                        >
                          Always for this session
                        </button>
                        <button onClick={() => updateTurn(topic!, turn.id, { web: 'declined' })}>No thanks</button>
                      </div>
                    </div>
                  )}
                  {turn.web === 'declined' && <p className="note">Web search skipped.</p>}
                </>
              ) : turn.error ? (
                <p className="error">Error: {turn.error}. Is Local RAG still running?</p>
              ) : (
                <p className="thinking">Searching {topic}…</p>
              )}
            </div>
            {turn.web === 'searching' && !turn.webResult && !turn.webError && (
              <div className="answer web">
                <p className="thinking">Searching the web…</p>
              </div>
            )}
            {turn.webResult && (
              <div className={answerClass(turn.webResult)}>
                <AnswerBody result={turn.webResult} />
              </div>
            )}
            {turn.webError && (
              <div className="answer">
                <p className="error">Web search failed: {turn.webError}. Is SearXNG running?</p>
              </div>
            )}
          </section>
        ))}
        <div ref={bottom} />
      </main>

      <form className="composer" onSubmit={onSubmit}>
        <textarea
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={onKeyDown}
          placeholder={topic ? `Ask about ${topic}… (Enter to send)` : 'Add documents first'}
          disabled={!topic}
          rows={2}
        />
        <button type="submit" disabled={busy || !topic || !question.trim()}>
          {busy ? 'Asking…' : 'Ask'}
        </button>
      </form>
    </>
  )
}
