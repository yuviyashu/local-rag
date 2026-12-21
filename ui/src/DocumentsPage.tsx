import { useEffect, useRef, useState, type DragEvent, type FormEvent } from 'react'
import {
  ACCEPTED_FILES,
  deleteDocument,
  deleteTopic,
  documents as fetchDocuments,
  ingestFile,
  type DocumentInfo,
  type Topic,
} from './api'

interface Upload {
  file: File
  state: 'waiting' | 'uploading' | 'done' | 'failed'
  detail?: string
}

interface Props {
  topics: Topic[]
  onChanged: () => Promise<void>
  onAsk: (topic: string) => void
}

function message(e: unknown) {
  return e instanceof Error ? e.message : String(e)
}

export default function DocumentsPage({ topics, onChanged, onAsk }: Props) {
  const [topic, setTopic] = useState('')
  const [uploads, setUploads] = useState<Upload[]>([])
  const [uploading, setUploading] = useState(false)
  const [dragging, setDragging] = useState(false)
  const [docs, setDocs] = useState<Record<string, DocumentInfo[]>>({})
  const [note, setNote] = useState<string | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)

  // Each topic's document list, reloaded whenever the topics change
  useEffect(() => {
    let cancelled = false
    Promise.all(topics.map(async (t) => [t.name, await fetchDocuments(t.name)] as const))
      .then((entries) => {
        if (!cancelled) setDocs(Object.fromEntries(entries))
      })
      .catch((e) => {
        if (!cancelled) setNote(`Couldn't load documents: ${message(e)}`)
      })
    return () => {
      cancelled = true
    }
  }, [topics])

  function addFiles(files: FileList | null) {
    if (!files) return
    const added = Array.from(files).map((file) => ({ file, state: 'waiting' as const }))
    setUploads((u) => [...u.filter((x) => x.state === 'waiting'), ...added])
    if (fileInput.current) fileInput.current.value = ''
  }

  function onDrop(e: DragEvent) {
    e.preventDefault()
    setDragging(false)
    addFiles(e.dataTransfer.files)
  }

  async function upload(e: FormEvent) {
    e.preventDefault()
    const t = topic.trim()
    if (!t || uploading) return
    setUploading(true)
    setNote(null)
    // One file at a time: embedding runs on this machine, so parallel uploads wouldn't be faster
    for (let i = 0; i < uploads.length; i++) {
      if (uploads[i].state !== 'waiting') continue
      setUploads((u) => u.map((x, j) => (j === i ? { ...x, state: 'uploading' } : x)))
      try {
        const { chunks } = await ingestFile(uploads[i].file, t)
        setUploads((u) => u.map((x, j) => (j === i ? { ...x, state: 'done', detail: `${chunks} chunks` } : x)))
      } catch (err) {
        setUploads((u) => u.map((x, j) => (j === i ? { ...x, state: 'failed', detail: message(err) } : x)))
      }
    }
    setUploading(false)
    await onChanged()
  }

  async function remove(t: string, name?: string) {
    const what = name ? `"${name}" from ${t}` : `the topic "${t}" and all its documents`
    if (!window.confirm(`Delete ${what}? This can't be undone.`)) return
    try {
      await (name ? deleteDocument(t, name) : deleteTopic(t))
      setNote(`Deleted ${what}.`)
      await onChanged()
    } catch (e) {
      setNote(`Delete failed: ${message(e)}`)
    }
  }

  const waiting = uploads.filter((u) => u.state === 'waiting').length

  return (
    <main className="documents">
      <section className="card">
        <h2>Upload documents</h2>
        <form onSubmit={upload} className="upload-form">
          <label className="field">
            <span>Topic</span>
            <input
              list="topic-names"
              value={topic}
              onChange={(e) => setTopic(e.target.value)}
              placeholder="Pick an existing topic or type a new one"
              disabled={uploading}
            />
            <datalist id="topic-names">
              {topics.map((t) => (
                <option key={t.name} value={t.name} />
              ))}
            </datalist>
          </label>

          <div
            className={dragging ? 'dropzone dragging' : 'dropzone'}
            onDragOver={(e) => {
              e.preventDefault()
              setDragging(true)
            }}
            onDragLeave={() => setDragging(false)}
            onDrop={onDrop}
          >
            <p>Drop files here, or</p>
            <button type="button" onClick={() => fileInput.current?.click()} disabled={uploading}>
              Choose files
            </button>
            <p className="hint">PDF, Word, PowerPoint, Excel, text, Markdown, HTML · up to 50 MB each</p>
            <input
              ref={fileInput}
              type="file"
              multiple
              accept={ACCEPTED_FILES}
              hidden
              onChange={(e) => addFiles(e.target.files)}
            />
          </div>

          {uploads.length > 0 && (
            <ul className="upload-list">
              {uploads.map((u, i) => (
                <li key={`${u.file.name}-${i}`} className={u.state}>
                  <span className="doc">{u.file.name}</span>
                  <span className="state">
                    {u.state === 'waiting' && 'Ready'}
                    {u.state === 'uploading' && 'Reading and indexing…'}
                    {u.state === 'done' && `Added · ${u.detail}`}
                    {u.state === 'failed' && `Failed · ${u.detail}`}
                  </span>
                </li>
              ))}
            </ul>
          )}

          <div className="form-actions">
            <button type="submit" className="primary" disabled={uploading || !topic.trim() || waiting === 0}>
              {uploading ? 'Uploading…' : waiting === 0 ? 'Upload' : `Upload ${waiting} ${waiting === 1 ? 'file' : 'files'}`}
            </button>
            {uploads.some((u) => u.state !== 'waiting') && !uploading && (
              <button type="button" onClick={() => setUploads((u) => u.filter((x) => x.state === 'waiting'))}>
                Clear finished
              </button>
            )}
          </div>
          <p className="hint">
            Files stay on this computer. Uploading a file with the same name into the same topic replaces it.
          </p>
        </form>
      </section>

      {note && <div className="status">{note}</div>}

      <section className="card">
        <h2>Your documents</h2>
        {topics.length === 0 && <p className="hint">No documents yet.</p>}
        {topics.map((t) => (
          <details key={t.name} className="topic-group">
            <summary>
              <strong>{t.name}</strong>
              <span className="hint">
                {t.documents} {t.documents === 1 ? 'document' : 'documents'} · {t.chunks} chunks
              </span>
            </summary>
            <ul className="doc-list">
              {(docs[t.name] ?? []).map((d) => (
                <li key={d.name}>
                  <span className="doc">{d.name}</span>
                  <span className="hint">{d.chunks} chunks</span>
                  <button className="danger" onClick={() => remove(t.name, d.name)}>
                    Delete
                  </button>
                </li>
              ))}
            </ul>
            <div className="form-actions">
              <button onClick={() => onAsk(t.name)}>Ask about {t.name}</button>
              <button className="danger" onClick={() => remove(t.name)}>
                Delete topic
              </button>
            </div>
          </details>
        ))}
      </section>
    </main>
  )
}
