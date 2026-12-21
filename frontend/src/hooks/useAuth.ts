import { useContext } from 'react'
import { AuthContext } from '../context/AuthContext'

export function useAuth() {
  const auth = useContext(AuthContext)
  if (!auth) throw new Error('Для useAuth требуется AuthProvider')
  return auth
}
