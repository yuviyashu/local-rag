import { useCallback, useEffect, useState } from 'react'
import { topics as fetchTopics, type Topic } from './api'
import AskPage from './AskPage'
import DocumentsPage from './DocumentsPage'
import StatusBanner from './StatusBanner'
import './App.css'

type Page = 'ask' | 'documents'

const TOPIC_KEY = 'local-rag-ui.topic'

function loadTopic(): string | null {
  try {
    return localStorage.getItem(TOPIC_KEY)
  } catch {
    return null
  }
}

function saveTopic(topic: string) {
  try {
    localStorage.setItem(TOPIC_KEY, topic)
  } catch {
    // storage unavailable; the topic just isn't remembered
  }
}

function pageFromHash(): Page {
  return window.location.hash === '#/documents' ? 'documents' : 'ask'
}

export default function App() {
  const [page, setPage] = useState<Page>(pageFromHash)
  const [topicList, setTopicList] = useState<Topic[]>([])
  const [topic, setTopic] = useState<string | null>(loadTopic)
  const [error, setError] = useState<string | null>(null)

  const refreshTopics = useCallback(
    () =>
      fetchTopics()
        .then((list) => {
          setTopicList(list)
          setError(null)
          // Keep the chosen topic if it still exists, otherwise pick the first one
          setTopic((current) => (current && list.some((t) => t.name === current) ? current : (list[0]?.name ?? null)))
        })
        .catch((e) => setError(`Couldn't load topics: ${e instanceof Error ? e.message : e}`)),
    [],
  )

  useEffect(() => {
    void refreshTopics()
  }, [refreshTopics])

  useEffect(() => {
    if (topic) saveTopic(topic)
  }, [topic])

  useEffect(() => {
    const onHash = () => setPage(pageFromHash())
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])

  function go(next: Page) {
    window.location.hash = next === 'documents' ? '#/documents' : '#/'
  }

  return (
    <div className="app">
      <header>
        <div>
          <h1>Local RAG</h1>
          <p className="sub">Private answers from your own documents. Your documents and questions stay on this computer.</p>
        </div>
        <nav className="tabs" aria-label="Pages">
          <button className={page === 'ask' ? 'tab active' : 'tab'} aria-current={page === 'ask'} onClick={() => go('ask')}>
            Ask
          </button>
          <button
            className={page === 'documents' ? 'tab active' : 'tab'}
            aria-current={page === 'documents'}
            onClick={() => go('documents')}
          >
            Documents
          </button>
        </nav>
      </header>
      <StatusBanner />
      {error && <div className="status">{error}</div>}

      {/* Both pages stay mounted so a conversation survives switching tabs */}
      <div className="page" hidden={page !== 'ask'}>
        <AskPage topics={topicList} topic={topic} onTopic={setTopic} onManageDocuments={() => go('documents')} />
      </div>
      <div className="page" hidden={page !== 'documents'}>
        <DocumentsPage
          topics={topicList}
          onChanged={refreshTopics}
          onAsk={(t) => {
            setTopic(t)
            go('ask')
          }}
        />
      </div>
    </div>
  )
}
