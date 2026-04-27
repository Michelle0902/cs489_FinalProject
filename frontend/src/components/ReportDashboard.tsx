import {
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'

export interface DashboardSeries {
  title: string
  xLabels: string[]
  values: number[]
}
export interface DashboardTable {
  title: string
  columns: string[]
  rows: string[][]
}
export interface DashboardPayload {
  chartSeries: DashboardSeries[]
  tables: DashboardTable[]
}

function shortLabel(s: string, max = 14) {
  if (s.length <= max) return s
  return `${s.slice(0, max - 1)}…`
}

export default function ReportDashboard({
  dashboard,
  fileName,
  company,
  year,
  status,
}: {
  dashboard: DashboardPayload | null | undefined
  fileName?: string
  company?: string
  year?: number
  status?: string
}) {
  const series = dashboard?.chartSeries ?? []
  const tables = dashboard?.tables ?? []
  const hasCharts = series.length > 0
  const hasTables = tables.length > 0

  if (status && status !== 'INDEXED') {
    return (
      <div className="dashboard-panel-inner">
        <h2>Report dashboard</h2>
        <p className="muted small">
          Charts and tables from the document will appear here after ingestion finishes.
        </p>
        <p className="muted small">
          <strong>Status:</strong> {status}
        </p>
      </div>
    )
  }

  if (!hasCharts && !hasTables) {
    return (
      <div className="dashboard-panel-inner">
        <h2>Report dashboard</h2>
        <p className="muted small">
          No chart or table data was extracted for this upload. This usually means the PDF had little
          numeric structure in the sampled text, or the model could not infer a safe series. Try a
          text-heavy annual report or a .txt sample with clear figures.
        </p>
        {fileName ? (
          <p className="muted small">
            <strong>File:</strong> {fileName}
            {company ? ` · ${company}` : ''}
            {year != null ? ` · ${year}` : ''}
          </p>
        ) : null}
      </div>
    )
  }

  return (
    <div className="dashboard-panel-inner">
      <h2>Report dashboard</h2>
      {fileName ? (
        <p className="dashboard-subhead muted small">
          {fileName}
          {company ? ` · ${company}` : ''}
          {year != null ? ` · ${year}` : ''}
        </p>
      ) : null}
      <p className="muted small dashboard-disclaimer">
        Visuals are built from numbers and tables inferred from report text, not from original PDF chart
        images.
      </p>

      {hasCharts ? (
        <section className="dash-section">
          <h3>Charts</h3>
          <div className="dash-charts">
            {series.map((s, idx) => {
              const data = s.xLabels.map((name, i) => ({
                name: shortLabel(name, 16),
                fullName: name,
                value: s.values[i] ?? 0,
              }))
              return (
                <div key={`${s.title}-${idx}`} className="dash-chart-card">
                  <h4>{s.title}</h4>
                  <div className="dash-chart-wrap">
                    <ResponsiveContainer width="100%" height={220}>
                      <BarChart data={data} margin={{ top: 8, right: 8, left: 0, bottom: 8 }}>
                        <CartesianGrid strokeDasharray="3 3" opacity={0.35} />
                        <XAxis dataKey="name" tick={{ fontSize: 11 }} interval={0} angle={-18} textAnchor="end" height={56} />
                        <YAxis tick={{ fontSize: 11 }} width={44} />
                        <Tooltip
                          formatter={(v: number) => [v.toLocaleString(), 'Value']}
                          labelFormatter={(_, payload) =>
                            payload?.[0]?.payload?.fullName != null
                              ? String(payload[0].payload.fullName)
                              : ''
                          }
                        />
                        <Bar dataKey="value" fill="var(--accent)" radius={[4, 4, 0, 0]} />
                      </BarChart>
                    </ResponsiveContainer>
                  </div>
                </div>
              )
            })}
          </div>
        </section>
      ) : null}

      {hasTables ? (
        <section className="dash-section">
          <h3>Tables</h3>
          {tables.map((t, ti) => (
            <div key={`${t.title}-${ti}`} className="dash-table-card">
              <h4>{t.title}</h4>
              <div className="table-scroll">
                <table className="dash-table">
                  <thead>
                    <tr>
                      {(t.columns.length > 0 ? t.columns : Array.from({ length: t.rows[0]?.length ?? 0 }, (_, i) => `Col ${i + 1}`)).map(
                        (c, ci) => (
                          <th key={ci}>{c}</th>
                        ),
                      )}
                    </tr>
                  </thead>
                  <tbody>
                    {t.rows.map((row, ri) => (
                      <tr key={ri}>
                        {row.map((cell, ci) => (
                          <td key={ci}>{cell}</td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          ))}
        </section>
      ) : null}
    </div>
  )
}
