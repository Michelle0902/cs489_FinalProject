import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from 'react-oidc-context'

export default function RequireAuth() {
  const auth = useAuth()
  const location = useLocation()

  if (auth.isLoading) {
    return <div className="page"><div className="card"><p>Loading authentication...</p></div></div>
  }

  if (!auth.isAuthenticated) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />
  }

  return <Outlet />
}