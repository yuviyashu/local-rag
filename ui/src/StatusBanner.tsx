import { useEffect, useState } from 'react'
import { status as fetchStatus, type Status } from './api'

/** Shows setup steps until Ollama is running with the models the app needs. Checks every 5 seconds. */
export default function StatusBanner() {
  const [status, setStatus] = useState<Status | null>(null)
  const [unreachable, setUnreachable] = useState(false)

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>
    let stopped = false
    const check = () =>
      fetchStatus()
        .then((s) => {
          setStatus(s)
          setUnreachable(false)
          if (!s.ready && !stopped) timer = setTimeout(check, 5000)
        })
        .catch(() => {
          setUnreachable(true)
          if (!stopped) timer = setTimeout(check, 5000)
        })
    check()
    return () => {
      stopped = true
      clearTimeout(timer)
    }
  }, [])

  if (unreachable) {
    return <div className="banner">Local RAG isn't responding. Start the app again from your Applications or Start menu.</div>
  }
  if (!status || status.ready) return null

  return (
    <div className="banner">
      <strong>One-time setup needed</strong>
      {!status.ollamaRunning ? (
        <ol>
          <li>
            Install Ollama from{' '}
            <a href="https://ollama.com/download" target="_blank" rel="noreferrer">
              ollama.com/download
            </a>{' '}
            and start it.
          </li>
          <li>
            In a terminal, download the models: <code>{status.missingModels.map((m) => `ollama pull ${m}`).join(' && ')}</code>
          </li>
        </ol>
      ) : (
        <p>
          Ollama is running, but these models are missing. In a terminal, run:{' '}
          <code>{status.missingModels.map((m) => `ollama pull ${m}`).join(' && ')}</code>
        </p>
      )}
      <p className="hint">This page updates by itself once it's done. Models are downloaded once; questions and documents never leave this computer.</p>
    </div>
  )
}
