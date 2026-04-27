import axios from 'axios'

let authToken: string | null = null

export function setApiAuthToken(token: string | null) {
  authToken = token
}

export const api = axios.create({
  baseURL: '',
})

api.interceptors.request.use((config) => {
  if (authToken) {
    config.headers.Authorization = `Bearer ${authToken}`
  } else {
    delete config.headers.Authorization
  }
  // Let the browser set multipart boundary; a default application/json Content-Type breaks file uploads.
  if (config.data instanceof FormData) {
    delete config.headers['Content-Type']
  }
  return config
})