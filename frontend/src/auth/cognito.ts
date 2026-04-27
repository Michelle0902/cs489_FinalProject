import type { AuthProviderProps } from 'react-oidc-context'

const redirectUri = 'http://localhost:5173'
const defaultHostedDomain = 'https://us-east-20z20lyt82.auth.us-east-2.amazoncognito.com'
const configuredHostedDomain = (import.meta.env.VITE_COGNITO_DOMAIN as string | undefined)?.trim() || defaultHostedDomain
const hostedDomain = configuredHostedDomain.replace(/\/(?:login|logout)\/?$/i, '').replace(/\/$/, '')
const userPoolIssuer = 'https://cognito-idp.us-east-2.amazonaws.com/us-east-2_0Z20lYt82'

export const cognitoAuthConfig: AuthProviderProps = {
  // Must be the user-pool issuer so OIDC discovery succeeds.
  authority: userPoolIssuer,
  client_id: 'j38ljlrg2h72ef0422bk1ntmq',
  redirect_uri: redirectUri,
  response_type: 'code',
  scope: 'phone openid email',
  automaticSilentRenew: false,
  onSigninCallback: () => {
    window.history.replaceState({}, document.title, window.location.pathname)
  },
}

export const cognitoClientId = 'j38ljlrg2h72ef0422bk1ntmq'
export const cognitoLogoutUri =
  import.meta.env.VITE_COGNITO_LOGOUT_URI ?? 'http://localhost:5173/login'
export const cognitoDomain = hostedDomain
export const useHostedLogout = import.meta.env.VITE_COGNITO_HOSTED_LOGOUT !== 'false'