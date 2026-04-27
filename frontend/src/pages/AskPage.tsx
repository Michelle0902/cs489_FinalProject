import { type FormEvent, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from 'react-oidc-context'
import { api } from '../api/client'
import { fullSignOut } from '../auth/logout'

export default function AskPage() {
  const auth = useAuth()
  const [question, setQuestion] = useState('Compare revenue growth from 2021 to 2023 and highlight risks')
  const [company, setCompany] = useState('')
  const [companies, setCompanies] = useState('')
  const [year, setYear] = useState<number | ''>('')
  const [reportType, setReportType] = useState('')
  const [answer, setAnswer] = useState<string | null>(null)
  const [sources, setSources] = useState<string[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [news, setNews] = useState('Fed raises interest rates again')
  const [newsUrl, setNewsUrl] = useState('')
  const [maxCompanies, setMaxCompanies] = useState(3)
  const [impactLoading, setImpactLoading] = useState(false)
  const [impactError, setImpactError] = useState<string | null>(null)
  const [impacts, setImpacts] = useState<Array<{
    company: string
    impact: 'positive' | 'negative' | 'neutral' | string
    summary: string
    risks: string
    confidence: number
    analysisMode?: string
    parseError?: boolean
    chunksUsed?: number
    profileSignalsUsed?: string
  }>>([])

  async function onSubmit(e: FormEvent) {
    e.preventDefault()
    setLoading(true)
    setError(null)
    setAnswer(null)
    setSources([])
    try {
      const companyList = companies
        .split(',')
        .map((s) => s.trim())
        .filter((s) => s.length > 0)

      const { data } = await api.post<{ answer: string; sources: string[] }>('/api/rag/ask', {
        question,
        company: company || null,
        companies: companyList.length > 0 ? companyList : null,
        year: year === '' ? null : year,
        reportType: reportType || null,
        topK: 8,
      })
      setAnswer(data.answer)
      setSources(data.sources ?? [])
    } catch {
      setError('Request failed. Ensure backend accepts Cognito access tokens.')
    } finally {
      setLoading(false)
    }
  }

  async function onAnalyzeNews(e: FormEvent) {
    e.preventDefault()
    if (news.trim().length === 0 && newsUrl.trim().length === 0) {
      setImpactError('Provide either news text or a news URL.')
      return
    }
    setImpactLoading(true)
    setImpactError(null)
    setImpacts([])
    try {
      const companyList = companies
        .split(',')
        .map((s) => s.trim())
        .filter((s) => s.length > 0)

      const { data } = await api.post<{
        news: string
        impacts: Array<{
          company: string
          impact: string
          summary: string
          risks: string
          confidence: number
          analysisMode?: string
          parseError?: boolean
          chunksUsed?: number
          profileSignalsUsed?: string
        }>
      }>('/api/rag/news-impact', {
        news,
        newsUrl: newsUrl || null,
        maxCompanies,
        topKPerCompany: 8,
        year: year === '' ? null : year,
        reportType: reportType || null,
        companies: companyList.length > 0 ? companyList : null,
      })
      setImpacts(data.impacts ?? [])
    } catch {
      setImpactError('News impact analysis failed. Ensure rag-query-service is running.')
    } finally {
      setImpactLoading(false)
    }
  }

  return (
    <div className="page">
      <div className="card wide">
        <h1>Financial Insights</h1>
        <p className="muted">Ask for trends, comparisons, risks, and reasoning across one or many companies.</p>
        <form onSubmit={onSubmit} className="form">
          <label>
            Question
            <textarea rows={4} value={question} onChange={(e) => setQuestion(e.target.value)} required />
          </label>
          <label>
            Single company filter (optional)
            <input value={company} onChange={(e) => setCompany(e.target.value)} placeholder="e.g. Tesla" />
          </label>
          <label>
            Multi-company filter (optional, comma-separated)
            <input value={companies} onChange={(e) => setCompanies(e.target.value)} placeholder="Apple, Microsoft" />
          </label>
          <label>
            Year filter (optional)
            <input type="number" value={year} onChange={(e) => setYear(e.target.value === '' ? '' : Number(e.target.value))} placeholder="e.g. 2025" />
          </label>
          <label>
            Report type filter (optional)
            <input value={reportType} onChange={(e) => setReportType(e.target.value)} placeholder="e.g. ANNUAL" />
          </label>
          {error ? <p className="error">{error}</p> : null}
          <button type="submit" disabled={loading}>{loading ? 'Analyzing...' : 'Generate Insights'}</button>
        </form>

        {answer ? (
          <section className="result">
            <h2>Insights</h2>
            <p className="answer">{answer}</p>
            {sources.length > 0 ? (
              <>
                <h3>Retrieved Context</h3>
                <ul className="sources">
                  {sources.map((s, i) => <li key={i}>{s.slice(0, 400)}{s.length > 400 ? '...' : ''}</li>)}
                </ul>
              </>
            ) : null}
          </section>
        ) : null}

        <section className="result">
          <h2>Portfolio-level News Impact</h2>
          <p className="muted">Analyze one macro signal across top relevant companies in your indexed corpus.</p>
          <form onSubmit={onAnalyzeNews} className="form">
            <label>
              News signal
              <textarea rows={3} value={news} onChange={(e) => setNews(e.target.value)} />
            </label>
            <label>
              News URL (optional, auto-fetch article text)
              <input
                value={newsUrl}
                onChange={(e) => setNewsUrl(e.target.value)}
                placeholder="https://example.com/news/article"
              />
            </label>
            <label>
              Max companies
              <input
                type="number"
                min={1}
                max={10}
                value={maxCompanies}
                onChange={(e) => setMaxCompanies(Number(e.target.value))}
              />
            </label>
            {impactError ? <p className="error">{impactError}</p> : null}
            <button type="submit" disabled={impactLoading}>
              {impactLoading ? 'Analyzing impact...' : 'Analyze News Impact'}
            </button>
          </form>

          {impacts.length > 0 ? (
            <>
              <h3>Impact Overview</h3>
              <ul className="sources">
                {impacts.map((r, i) => (
                  <li key={`${r.company}-${i}`}>
                    <strong>{r.company}</strong> {"->"} {r.impact.toUpperCase()} (confidence {(r.confidence * 100).toFixed(0)}%)
                    <br />
                    {r.summary}
                    <br />
                    <span className="muted">
                      mode={r.analysisMode ?? 'unknown'}
                      {typeof r.parseError === 'boolean' ? `, parseError=${String(r.parseError)}` : ''}
                      {typeof r.chunksUsed === 'number' ? `, chunksUsed=${r.chunksUsed}` : ''}
                    </span>
                    {r.profileSignalsUsed ? (
                      <>
                        <br />
                        <span className="muted">profileSignals: {r.profileSignalsUsed}</span>
                      </>
                    ) : null}
                    {r.risks ? (
                      <>
                        <br />
                        <em>Risks:</em> {r.risks}
                      </>
                    ) : null}
                  </li>
                ))}
              </ul>
            </>
          ) : null}
        </section>

        <nav className="nav-inline">
          <Link to="/upload">Upload</Link>
          <a href="#" onClick={(e) => { e.preventDefault(); void fullSignOut(auth) }}>Reset local session</a>
        </nav>
      </div>
    </div>
  )
}