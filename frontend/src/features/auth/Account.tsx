import { api } from '../../shared/api'
import { Notice } from '../../shared/components'
import { Feedback, QueryStatus, useResource, useSave, type Workspace } from '../../shared/workflow'
import { GoogleMark } from './GoogleMark'

export function Account({ workspace }: { workspace: Workspace }) {
  const providers = useResource<{ google: boolean }>(workspace, '/auth/providers')
  const link = useResource<{ linked: boolean }>(workspace, '/auth/google/link')
  const save = useSave()
  const result = new URLSearchParams(location.search).get('google')
  return <>
    <div className="management-note"><strong>{workspace.user.name}</strong><p>{workspace.user.business_name} · {workspace.user.role.toLowerCase()}</p></div>
    <section className="management-section account-panel">
      <h2>Google sign-in</h2>
      <QueryStatus query={providers} /><QueryStatus query={link} /><Feedback save={save} />
      {result === 'linked' && <div className="success-note" role="status">Google account linked. You can sign in with it next time.</div>}
      {result === 'link-failed' && <Notice>Linking failed. Choose the Google account with the same verified email address as your ShelfSync account.</Notice>}
      {link.data?.linked ? <p>Your Google account is linked.</p> : providers.data?.google ?
        <><p>Link the Google account that uses your ShelfSync email address.</p>
          <button className="secondary" disabled={save.busy || !link.isSuccess} onClick={() => void save.run(async () => {
            const response = await api<{ url: string }>('/auth/google/link', 'POST')
            location.assign(response.url)
          }, 'Opening Google')}><GoogleMark /> Link Google account</button></>
        : providers.isSuccess && <p>Google sign-in needs to be configured on the ShelfSync server.</p>}
    </section>
  </>
}
