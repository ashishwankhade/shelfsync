import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Navigate, Route, Routes, useNavigate } from 'react-router-dom'
import { api, ApiError, errorText, type Staff } from '../shared/api'
import { Register } from '../features/register/Register'
import { demoStaff } from '../features/register/demo'
import { Brand, Notice } from '../shared/components'
import { Auth } from '../features/auth/Auth'
import { Home } from '../features/public/Home'

export function App() {
  const client = useQueryClient()
  const navigate = useNavigate()
  const [demo, setDemo] = useState(() => location.pathname === '/demo' || sessionStorage.getItem('shelfsync-demo') === 'true')
  const [logoutError, setLogoutError] = useState('')
  const staff = useQuery({
    queryKey: ['staff'], queryFn: async () => {
      try { return await api<Staff>('/auth/me') } catch (error) {
        if (error instanceof ApiError && error.status === 401) return null
        throw error
      }
    },
    enabled: !demo,
  })

  useEffect(() => {
    if (demo) sessionStorage.setItem('shelfsync-demo', 'true')
  }, [demo])

  function enterDemo() {
    sessionStorage.setItem('shelfsync-demo', 'true')
    setDemo(true)
    navigate('/register')
  }

  async function logout() {
    setLogoutError('')
    if (demo) {
      sessionStorage.removeItem('shelfsync-demo')
      setDemo(false)
    } else {
      try { await api('/auth/logout', 'POST') } catch (error) {
        if (!(error instanceof ApiError && error.status === 401)) {
          setLogoutError(errorText(error))
          return
        }
      }
      client.removeQueries({ predicate: query => query.queryKey[0] !== 'staff' })
      client.setQueryData(['staff'], null)
    }
    navigate('/sign-in', { replace: true })
  }

  const user = demo ? demoStaff : staff.data
  const workspace = user ? <Register key={user.id} user={user} demo={demo} logout={logout} logoutError={logoutError} /> :
    staff.isPending ? <main className="app-loading"><Brand /><p role="status">Opening workspace…</p></main> :
    staff.isError ? <main className="app-loading"><Brand /><Notice>{errorText(staff.error)}</Notice>
      <button className="primary" onClick={enterDemo}>Explore demo workspace</button>
      <button className="secondary" onClick={() => void staff.refetch()}>Try connecting again</button></main> :
    <Navigate to="/sign-in" replace />

  return <Routes>
    <Route path="/" element={<Home signedIn={Boolean(user)} />} />
    <Route path="/demo" element={<Navigate to="/register" replace />} />
    <Route path="/sign-in" element={user ? <Navigate to="/register" replace /> : <Auth key="login" mode="login" demo={enterDemo} />} />
    <Route path="/recover" element={<Auth key="recover" mode="recover" demo={enterDemo} />} />
    <Route path="/reset-password" element={<Auth key="reset" mode="reset" demo={enterDemo} />} />
    <Route path="/accept-invite" element={<Auth key="accept" mode="accept" demo={enterDemo} />} />
    <Route path="/:view" element={workspace} />
    <Route path="*" element={<Navigate to="/register" replace />} />
  </Routes>
}
