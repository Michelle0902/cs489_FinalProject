import type { AuthContextProps } from 'react-oidc-context'
import { setApiAuthToken } from '../api/client'
import { cognitoClientId, cognitoDomain, cognitoLogoutUri, useHostedLogout } from './cognito'

const KNOWN_AUTH_KEYS = [
  'token',
  'oidc.user:',
  'oidc.state:',
  'oidc.nonce:',
  'oidc.code_verifier:',
]

function clearStorage(store: Storage) {
  const keys = Object.keys(store)
  for (const key of keys) {
    if (KNOWN_AUTH_KEYS.some((prefix) => key === prefix || key.startsWith(prefix))) {
      store.removeItem(key)
    }
  }
}

function clearClientCookies() {
  const cookies = document.cookie.split(';')
  for (const entry of cookies) {
    const name = entry.split('=')[0]?.trim()
    if (!name) continue
    document.cookie = `${name}=; Max-Age=0; path=/`
  }
}

/**
 * Clears app-side auth state. Hosted UI logout is opt-in because Cognito rejects
 * the redirect unless the app client's sign-out URL is configured exactly.
 */
export async function fullSignOut(auth: AuthContextProps) {
  try {
    await auth.removeUser()
  } catch {
    // best-effort
  }

  setApiAuthToken(null)
  clearStorage(localStorage)
  clearStorage(sessionStorage)
  clearClientCookies()

  if (useHostedLogout && cognitoDomain) {
    const url = new URL('/logout', cognitoDomain)
    url.searchParams.set('client_id', cognitoClientId)
    url.searchParams.set('logout_uri', cognitoLogoutUri)
    window.location.assign(url.toString())
    return
  }

  window.location.assign('/login')
}