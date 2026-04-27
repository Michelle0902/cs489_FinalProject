import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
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
  dashboard?: DashboardPayload | null
}

export default function DashboardPage() {
  const auth = useAuth()
  const { id } = useParams<{ id: string }>()
  const [doc, setDoc] = useState<DocumentMetadata | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    if (!id) {
      setError('Missing document id in URL.')
      setLoading(false)
      return
    }

    let cancelled = false

    async function load() {
      setLoading(true)
      setError(null)
      try {
        const { data } = await api.get<DocumentMetadata>(`/api/documents/${id}`)
        if (!cancelled) {
          setDoc(data)
        }
      } catch (err) {
        if (cancelled) return
        if (axios.isAxiosError(err)) {
          const status = err.response?.status
          const raw = err.response?.data
          const detail =
            typeof raw === 'string'
              ? raw
              : raw && typeof raw === 'object' && 'message' in raw
                ? String((raw as { message: unknown }).message)
                : err.message
          setError(`Failed to load dashboard${status ? ` (${status})` : ''}${detail ? `: ${detail}` : ''}`)
        } else {
          setError('Failed to load dashboard.')
        }
      } finally {
        if (!cancelled) {
          setLoading(false)
        }
      }
    }

    void load()
    return () => {
      cancelled = true
    }
  }, [id])

  return (
    <div className="page dashboard-page">
      <div className="card dashboard-full">
        <h1>Report dashboard</h1>
        <p className="muted">Explore extracted charts and tables for this uploaded report.</p>

        {loading ? <p className="muted">Loading dashboard...</p> : null}
        {error ? <p className="error">{error}</p> : null}

        {doc ? (
          <ReportDashboard
            dashboard={doc.dashboard}
            fileName={doc.fileName}
            company={doc.company}
            year={doc.year}
            status={doc.status}
          />
        ) : null}

        <nav className="nav-inline">
          <Link to="/upload">Upload</Link>
          <Link to="/ask">Ask</Link>
          <a href="#" onClick={(e) => { e.preventDefault(); void fullSignOut(auth) }}>Log out</a>
        </nav>
      </div>
    </div>
  )
}
