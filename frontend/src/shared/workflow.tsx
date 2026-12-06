import { useState, type FormEvent, type ReactNode } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api, errorText, type Branch, type Staff } from './api'
import { Notice } from './components'
import { Dialog } from './Dialog'

export type Workspace = { user: Staff; branch?: Branch; branches: Branch[] }

export function useResource<T>(workspace: Workspace, route: string | null) {
  return useQuery({
    queryKey: ['management', workspace.user.id, route],
    queryFn: () => api<T>(route!),
    enabled: route !== null,
  })
}

export function useSave() {
  const query = useQueryClient()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [feedback, setFeedback] = useState('')
  async function run(action: () => Promise<unknown>, message = 'Changes saved') {
    if (busy) return false
    setBusy(true); setError(''); setFeedback('')
    try {
      await action()
      void query.invalidateQueries()
      setFeedback(message)
      return true
    } catch (failure) {
      setError(failure instanceof Error && !(failure instanceof TypeError) ? failure.message : errorText(failure))
      return false
    } finally {
      setBusy(false)
    }
  }
  return { busy, error, feedback, run }
}

export function Feedback({ save }: { save: ReturnType<typeof useSave> }) {
  return <>{save.error && <Notice>{save.error}</Notice>}
    {save.feedback && <div className="success-note" role="status">{save.feedback}</div>}</>
}

export function QueryStatus({ query }: { query: { isLoading: boolean; isError: boolean; error: unknown } }) {
  return <>{query.isLoading && <p role="status">Loading…</p>}{query.isError && <Notice>{errorText(query.error)}</Notice>}</>
}

export function Editor({ title, close, save, submit, children, label = 'Save' }: {
  title: string; close: () => void; save: ReturnType<typeof useSave>; submit: (values: FormData) => Promise<unknown>;
  children: ReactNode; label?: string
}) {
  async function handle(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    if (await save.run(() => submit(values))) close()
  }

  return <Dialog title={title} close={close} busy={save.busy}>
    <form className="form-stack" onSubmit={event => void handle(event)}>
      {save.error && <Notice>{save.error}</Notice>}
      <fieldset className="form-fields" disabled={save.busy}>{children}</fieldset>
      <button className="primary wide" disabled={save.busy}>{save.busy ? 'Saving…' : label}</button>
    </form>
  </Dialog>
}

export function Grid({ columns, rows, empty = 'No records found' }: {
  columns: string[]; rows: { id: string; cells: ReactNode[] }[]; empty?: string
}) {
  if (!rows.length) return <div className="management-empty">{empty}</div>
  return <div className="table-wrap"><table><thead><tr>{columns.map(column => <th key={column}>
    {column || <span className="sr-only">Actions</span>}</th>)}</tr></thead>
    <tbody>{rows.map(row => <tr key={row.id}>{row.cells.map((cell, index) => <td key={index}>{cell}</td>)}</tr>)}</tbody></table></div>
}

export function text(values: FormData, field: string) {
  return String(values.get(field) ?? '').trim()
}
