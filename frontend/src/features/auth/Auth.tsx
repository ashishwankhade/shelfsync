import { useEffect, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowLeft, ArrowRight, Eye, EyeOff, ShoppingBasket } from 'lucide-react'
import { api, errorText, type Staff } from '../../shared/api'
import { Brand, Notice } from '../../shared/components'
import { GoogleMark } from './GoogleMark'

export function Auth({ mode, demo }: { mode: 'login' | 'recover' | 'reset' | 'accept'; demo: () => void }) {
  const client = useQueryClient()
  const { data: providers } = useQuery({
    queryKey: ['auth-providers'], queryFn: () => api<{ google: boolean }>('/auth/providers'), enabled: mode === 'login',
  })
  const googleResult = new URLSearchParams(location.search).get('google')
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
        {mode === 'login' && <Link className="back-link" to="/"><ArrowLeft size={16} /> Home</Link>}
        {mode !== 'login' && <Link className="back-link" to="/sign-in"><ArrowLeft size={16} /> Back to sign in</Link>}
        <h1>{title}</h1>
        {mode === 'login' && <p>Sign in to your ShelfSync workspace.</p>}
        {failure && <Notice>{failure}</Notice>}
        {mode === 'login' && googleResult === 'unlinked' && <Notice>Sign in with your ShelfSync password, then link your Google account in Account settings.</Notice>}
        {mode === 'login' && googleResult === 'failed' && <Notice>Google sign-in was interrupted. Try again or use your password.</Notice>}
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
        {mode === 'login' && providers?.google && <a className="secondary auth-demo" href="/oauth2/authorization/google"><GoogleMark /> Sign in with Google</a>}
        {mode === 'login' && <button className="secondary auth-demo" onClick={demo}>Explore demo workspace</button>}
      </div>
    </section>
  </main>
}
