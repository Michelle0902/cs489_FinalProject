import { useEffect } from 'react'
import { useAuth } from 'react-oidc-context'
import AppRouter from './router/AppRouter'
import { setApiAuthToken } from './api/client'

export default function App() {
  const auth = useAuth()

  useEffect(() => {
    setApiAuthToken(auth.user?.access_token ?? null)
  }, [auth.user?.access_token])

  return <AppRouter />
}