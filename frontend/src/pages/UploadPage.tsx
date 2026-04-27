import { type FormEvent, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from 'react-oidc-context'
import axios from 'axios'
import { api } from '../api/client'
import { fullSignOut } from '../auth/logout'
import ReportDashboard, { type DashboardPayload } from '../components/ReportDashboard'

type DocumentStatus = 'QUEUED' | 'PROCESSING' | 'INDEXED' | 'FAILED'

interface DocumentMetadata {
  id: string
  fileName: string
  company: string
  year: number
  reportType: string
  status: DocumentStatus
  summary?: string | null
  keyMetrics?: Record<string, string>
  keywords?: string[]
  suggestedQuestions?: string[]
  dashboard?: DashboardPayload | null
}

interface AlertItem {
  alertId: string
  documentId: string
  company: string
  year: number
  severity: 'INFO' | 'WARN' | 'CRITICAL'
  title: string
  message: string
  evidence?: Record<string, string>
  occurredAt: string
}

const TERMINAL: DocumentStatus[] = ['INDEXED', 'FAILED']

export default function UploadPage() {
  const auth = useAuth()
  const [company, setCompany] = useState('')
  const [year, setYear] = useState(new Date().getFullYear())
  const [reportType, setReportType] = useState('ANNUAL')
  const [file, setFile] = useState<File | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [doc, setDoc] = useState<DocumentMetadata | null>(null)
  const [alerts, setAlerts] = useState<AlertItem[]>([])
  const [loading, setLoading] = useState(false)
  const pollRef = useRef<number | null>(null)
  const alertRef = useRef<number | null>(null)

  useEffect(() => {
    void fetchAlerts()
    alertRef.current = window.setInterval(() => {
      void fetchAlerts()
    }, 8000)
    return () => {
      if (pollRef.current) window.clearInterval(pollRef.current)
      if (alertRef.current) window.clearInterval(alertRef.current)
    }
  }, [company])

  async function fetchAlerts() {
    try {
      const query = company ? `?company=${encodeURIComponent(company)}&limit=10` : '?limit=10'
      const { data } = await api.get<AlertItem[]>(`/api/alerts${query}`)
      setAlerts(data ?? [])
    } catch {
      // keep quiet; alerts are supplemental UX
    }
  }

  async function pollStatus(id: string) {
    if (pollRef.current) window.clearInterval(pollRef.current)
    pollRef.current = window.setInterval(async () => {
      try {
        const { data } = await api.get<DocumentMetadata>(`/api/documents/${id}`)
        setDoc(data)
        if (TERMINAL.includes(data.status)) {
          if (pollRef.current) window.clearInterval(pollRef.current)
          pollRef.current = null
          void fetchAlerts()
        }
      } catch {
        // swallow transient errors; poll continues
      }
    }, 1500)
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault()
    if (!file) {
      setError('Choose a file (.pdf, .txt, .docx, .html, or .htm).')
      return
    }
    setLoading(true)
    setError(null)
    setDoc(null)

    const form = new FormData()
    form.append('file', file)
    form.append('company', company)
    form.append('year', String(year))
    form.append('reportType', reportType)

    try {
      const { data } = await api.post<DocumentMetadata>('/api/documents/upload', form)
      setDoc(data)
      void pollStatus(data.id)
    } catch (err) {
      if (axios.isAxiosError(err)) {
        const status = err.response?.status
        const raw = err.response?.data
        let detail =
          typeof raw === 'string'
            ? raw
            : raw && typeof raw === 'object' && 'message' in raw
              ? String((raw as { message: unknown }).message)
              : err.message
        if (typeof detail === 'string' && detail.startsWith('{') && detail.includes('"message"')) {
          try {
            const parsed = JSON.parse(detail) as { message?: string }
            if (parsed.message) detail = parsed.message
          } catch {
            /* keep detail */
          }
        }
        if (status === 401 || status === 403) {
          setError('Not authorized. Ensure the BFF validates your Cognito JWT or permits this route.')
        } else if (status === 503) {
          setError(
            detail && detail.length > 0
              ? detail
              : 'Service unavailable (503). Kafka is probably not running — start it with docker compose, then retry.',
          )
        } else if (status === 502) {
          setError(
            detail && detail.length > 0
              ? detail
              : 'Bad gateway (502). document-service may be down or not registered with Eureka.',
          )
        } else {
          setError(
            `Upload failed${status != null ? ` (${status})` : ''}${detail && detail !== 'Request failed with status code ' + status ? `: ${detail}` : ''}. If the BFF is up, check document-service logs and that Kafka is running on port 9092.`,
          )
        }
      } else {
        setError('Upload failed. Check network and that the BFF is running.')
      }
    } finally {
      setLoading(false)
    }
  }

  const statusLabel = doc
    ? ({
        QUEUED: 'Queued for ingestion...',
        PROCESSING: 'Processing (extracting, indexing, summarizing, and risk checks)...',
        INDEXED: 'Indexed - ready with insights',
        FAILED: 'Ingestion failed',
      } as Record<DocumentStatus, string>)[doc.status]
    : null

  return (
    <div className="page upload-hub">
      <div className="upload-layout">
        <div className="card upload-main">
        <h1>Upload report</h1>
        <p className="muted">Upload to Kafka ingestion pipeline with auto-summary, suggestions, and smart alerts.</p>
        <form onSubmit={onSubmit} className="form">
          <label>
            Company
            <input value={company} onChange={(e) => setCompany(e.target.value)} required />
          </label>
          <label>
            Year
            <input type="number" value={year} onChange={(e) => setYear(Number(e.target.value))} required />
          </label>
          <label>
            Report type
            <input value={reportType} onChange={(e) => setReportType(e.target.value)} required />
          </label>
          <label>
            File
            <input type="file" accept=".pdf,.txt,.docx,.html,.htm,application/vnd.openxmlformats-officedocument.wordprocessingml.document,text/html" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
          </label>
          {error ? <p className="error">{error}</p> : null}
          {doc ? (
            <div className="result">
              <p>
                <strong>{doc.fileName}</strong> - id <code>{doc.id}</code>
              </p>
              <p className={doc.status === 'FAILED' ? 'error' : doc.status === 'INDEXED' ? 'ok' : 'muted'}>
                Status: <strong>{doc.status}</strong> - {statusLabel}
              </p>
              {doc.status === 'INDEXED' ? (
                <p className="dashboard-linkline">
                  View all visuals in the full page dashboard:{' '}
                  <Link to={`/dashboard/${doc.id}`}>Open dashboard</Link>
                </p>
              ) : null}

              {doc.status === 'INDEXED' && doc.summary ? (
                <>
                  <h3>Summary</h3>
                  <p className="answer">{doc.summary}</p>

                  {doc.keyMetrics && Object.keys(doc.keyMetrics).length > 0 ? (
                    <>
                      <h3>Key Metrics</h3>
                      <ul className="sources">
                        {Object.entries(doc.keyMetrics).map(([k, v]) => (
                          <li key={k}><strong>{k}:</strong> {v}</li>
                        ))}
                      </ul>
                    </>
                  ) : null}

                  {doc.keywords && doc.keywords.length > 0 ? (
                    <>
                      <h3>Keywords</h3>
                      <p className="muted">{doc.keywords.join(', ')}</p>
                    </>
                  ) : null}

                  {doc.suggestedQuestions && doc.suggestedQuestions.length > 0 ? (
                    <>
                      <h3>Suggested Questions</h3>
                      <ul className="sources">
                        {doc.suggestedQuestions.map((q, i) => <li key={i}>{q}</li>)}
                      </ul>
                    </>
                  ) : null}
                </>
              ) : null}
            </div>
          ) : null}
          <button type="submit" disabled={loading}>{loading ? 'Uploading...' : 'Upload'}</button>
        </form>

        {alerts.length > 0 ? (
          <section className="result">
            <h2>Smart Alerts</h2>
            <ul className="sources">
              {alerts.map((a) => (
                <li key={a.alertId}>
                  <strong>[{a.severity}] {a.company} {a.year}:</strong> {a.message}
                </li>
              ))}
            </ul>
          </section>
        ) : null}

        <nav className="nav-inline">
          <Link to="/ask">Ask</Link>
          <a href="#" onClick={(e) => { e.preventDefault(); void fullSignOut(auth) }}>Log out</a>
        </nav>
        </div>

        <aside className="card dashboard-aside" aria-label="Report dashboard">
          {doc ? (
            <ReportDashboard
              dashboard={doc.dashboard}
              fileName={doc.fileName}
              company={doc.company}
              year={doc.year}
              status={doc.status}
            />
          ) : (
            <div className="dashboard-panel-inner">
              <h2>Report dashboard</h2>
              <p className="muted small">
                Upload a report to see extracted charts and tables beside the summary. The panel updates while the document
                is processed.
              </p>
            </div>
          )}
        </aside>
      </div>
    </div>
  )
}
