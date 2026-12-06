import { useEffect, useRef, type ReactNode } from 'react'
import { X } from 'lucide-react'

export function Dialog({ title, children, close, busy = false, wide = false }: {
  title: string; children: ReactNode; close: () => void; busy?: boolean; wide?: boolean
}) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = ref.current
    element?.showModal()
    return () => element?.close()
  }, [])
  return <dialog ref={ref} className={wide ? "dialog wide-dialog" : "dialog"} aria-label={title} onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <div className="dialog-heading"><h2>{title}</h2>
      <button className="icon-button" aria-label="Close dialog" disabled={busy} onClick={close}><X size={20} /></button></div>
    {children}
  </dialog>
}
