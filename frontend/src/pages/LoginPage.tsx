import { Link, Navigate } from 'react-router-dom'
import { useAuth } from 'react-oidc-context'
import { useState } from 'react'
import { useHostedLogout } from '../auth/cognito'
import { fullSignOut } from '../auth/logout'

export default function LoginPage() {
  const auth = useAuth()
  const [signingIn, setSigningIn] = useState(false)

  async function signIn() {
    if (signingIn) return
    setSigningIn(true)
    try {
      await auth.clearStaleState()
      await auth.signinRedirect()
    } finally {
      setSigningIn(false)
    }
  }

  if (auth.isLoading) {
    return <div className="page"><div className="card"><p>Loading authentication...</p></div></div>
  }

  if (auth.error) {
    return <div className="page"><div className="card"><p className="error">Authentication error: {auth.error.message}</p></div></div>
  }

  if (auth.isAuthenticated) {
    return <Navigate to="/upload" replace />
  }

  return (
    <div className="page">
      <div className="card">
        <h1>FinSight AI</h1>
        <p className="muted">Sign in with Amazon Cognito to upload reports and ask questions.</p>

        <div className="form">
          <button type="button" disabled={signingIn} onClick={() => void signIn()}>
            {signingIn ? 'Redirecting...' : 'Sign in with Cognito'}
          </button>
          <button type="button" className="secondary" onClick={() => void fullSignOut(auth)}>
            {useHostedLogout ? 'Full Sign out' : 'Log out'}
          </button>
        </div>

        <nav className="nav-inline">
          <Link to="/upload">Upload</Link>
          <Link to="/ask">Ask</Link>
        </nav>
      </div>
    </div>
  )
}