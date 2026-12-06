import { useEffect, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom'
import { ArrowLeft, ArrowRight, Eye, EyeOff, ShoppingBasket } from 'lucide-react'
import { api, ApiError, errorText, type Staff } from './api'
import { Register } from './Register'
import { demoStaff } from './demo'
import { Brand, Notice } from './components'

function Auth({ mode, demo }: { mode: 'login' | 'recover' | 'reset' | 'accept'; demo: () => void }) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  const [sent, setSent] = useState(false)
  const [visible, setVisible] = useState(false)
  const [token] = useState(() => new URLSearchParams(location.hash.slice(1)).get('token'))
  const passwordLink = mode === 'reset' || mode === 'accept'
  const title = { login: 'Welcome back', recover: 'Reset your password', reset: 'Choose a new password', accept: 'Accept your invitation' }[mode]

  useEffect(() => {
    if (passwordLink && token) history.replaceState(null, '', location.pathname + location.search)
  }, [passwordLink, token])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setFailure('')
    const data = new FormData(event.currentTarget)
    try {
      if (mode === 'login') {
        const staff = await api<Staff>('/auth/login', 'POST', { email: data.get('email'), password: data.get('password') })
        client.setQueryData(['staff'], staff)
        navigate('/register', { replace: true })
      } else if (mode === 'recover') {
        await api('/auth/recover', 'POST', { email: data.get('email') })
        setSent(true)
      } else {
        await api('/auth/' + mode, 'POST', { token, password: data.get('password') })
        navigate('/sign-in', { replace: true })
      }
    } catch (error) {
      setFailure(errorText(error))
    } finally {
      setBusy(false)
    }
  }

  return <main className="auth-layout">
    <section className="auth-art">
      <Brand />
      <div className="auth-art-content"><div className="auth-emblem"><ShoppingBasket size={64} strokeWidth={1.4} /></div>
        <h2>Good days start<br />at the register.</h2><p>Checkout, stock and shifts in one workspace.</p>
      </div>
    </section>
    <section className="auth-section">
      <div className="auth-mobile-brand"><Brand /></div>
      <div className="auth-card">
        {mode !== 'login' && <Link className="back-link" to="/sign-in"><ArrowLeft size={16} /> Back to sign in</Link>}
        <h1>{title}</h1>
        {mode === 'login' && <p>Sign in to your ShelfSync workspace.</p>}
        {failure && <Notice>{failure}</Notice>}
        {sent ? <div role="status" className="success-note">If the email is registered, a reset link is on its way.</div> :
          passwordLink && !token ? <Notice>Open the original link from your email to continue.</Notice> :
          <form className="form-stack" onSubmit={submit}>
            {!passwordLink && <label>Email<input name="email" type="email" autoComplete="username" required placeholder="you@yourstore.com" /></label>}
            {mode !== 'recover' && <label>Password
              <span className="password-box"><input name="password" type={visible ? 'text' : 'password'}
                autoComplete={passwordLink ? 'new-password' : 'current-password'} minLength={passwordLink ? 12 : undefined}
                required placeholder={passwordLink ? 'At least 12 characters' : 'Enter your password'} />
                <button type="button" className="icon-button" aria-label={visible ? 'Hide password' : 'Show password'} onClick={() => setVisible(!visible)}>
                  {visible ? <EyeOff size={18} /> : <Eye size={18} />}
                </button></span>
            </label>}
            {mode === 'login' && <Link className="text-link forgot-link" to="/recover">Forgot password?</Link>}
            <button className="primary auth-submit" disabled={busy}>{busy ? 'Please wait…' :
              { login: 'Sign in', recover: 'Send reset link', reset: 'Save password', accept: 'Set password' }[mode]}<ArrowRight size={17} /></button>
          </form>}
        {mode === 'login' && <button className="secondary auth-demo" onClick={demo}>Explore demo workspace</button>}
      </div>
    </section>
  </main>
}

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
    <Route path="/" element={<Navigate to="/register" replace />} />
    <Route path="/demo" element={<Navigate to="/register" replace />} />
    <Route path="/sign-in" element={user ? <Navigate to="/register" replace /> : <Auth key="login" mode="login" demo={enterDemo} />} />
    <Route path="/recover" element={<Auth key="recover" mode="recover" demo={enterDemo} />} />
    <Route path="/reset-password" element={<Auth key="reset" mode="reset" demo={enterDemo} />} />
    <Route path="/accept-invite" element={<Auth key="accept" mode="accept" demo={enterDemo} />} />
    <Route path="/:view" element={workspace} />
    <Route path="*" element={<Navigate to="/register" replace />} />
  </Routes>
}
