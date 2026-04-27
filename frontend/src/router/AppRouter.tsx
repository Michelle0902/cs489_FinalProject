import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from 'react-oidc-context'
import RequireAuth from '../auth/RequireAuth'
import LoginPage from '../pages/LoginPage'
import UploadPage from '../pages/UploadPage'
import AskPage from '../pages/AskPage'
import DashboardPage from '../pages/DashboardPage'

function HomeRedirect() {
  const auth = useAuth()
  if (auth.isLoading) return <div className="page"><div className="card"><p>Loading...</p></div></div>
  return <Navigate to={auth.isAuthenticated ? '/upload' : '/login'} replace />
}

export default function AppRouter() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<HomeRedirect />} />
        <Route path="/login" element={<LoginPage />} />

        <Route element={<RequireAuth />}>
          <Route path="/upload" element={<UploadPage />} />
          <Route path="/ask" element={<AskPage />} />
          <Route path="/dashboard/:id" element={<DashboardPage />} />
        </Route>
      </Routes>
    </BrowserRouter>
  )
}