import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { ArrowRight, Banknote, CreditCard, QrCode, Wallet, X } from 'lucide-react'
import { cents, methods, money, type Method, type Shift } from './api'
import { Notice } from './components'

export function Dialog({ title, children, close, busy = false }: {
  title: string; children: ReactNode; close: () => void; busy?: boolean
}) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = ref.current
    element?.showModal()
    return () => element?.close()
  }, [])
  return <dialog ref={ref} className="dialog" aria-label={title} onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <div className="dialog-heading"><h2>{title}</h2>
      <button className="icon-button" aria-label="Close dialog" disabled={busy} onClick={close}><X size={20} /></button></div>
    {children}
  </dialog>
}

const paymentIcons = { CASH: Banknote, CARD: CreditCard, UPI: QrCode, WALLET: Wallet }

export function PaymentDialog({ total, currency, busy, failure, close, confirm }: {
  total: number; currency: string; busy: boolean; failure: string; close: () => void; confirm: (method: Method, cash?: number) => void
}) {
  const [method, setMethod] = useState<Method>('CASH')
  const [cash, setCash] = useState(total.toFixed(2))
  const validCash = cash !== '' && Number.isFinite(Number(cash)) && cents(Number(cash)) >= cents(total)
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (method !== 'CASH' || validCash) confirm(method, method === 'CASH' ? Number(cash) : undefined)
  }
  return <Dialog title="Take payment" close={close} busy={busy}>
    <form className="form-stack" onSubmit={submit}>
      <div className="payment-total"><span>Amount due</span><strong>{money(total, currency)}</strong></div>
      {failure && <Notice>{failure}</Notice>}
      <fieldset className="methods"><legend>Payment method</legend>
        {(Object.keys(methods) as Method[]).map(key => {
          const Icon = paymentIcons[key]
          return <label key={key}><input type="radio" name="tender" checked={method === key}
            disabled={busy} onChange={() => setMethod(key)} /><Icon size={21} />{methods[key]}</label>
        })}
      </fieldset>
      {method === 'CASH' ? <label>Cash received<input type="number" min={total} step="0.01" inputMode="decimal"
        required value={cash} disabled={busy} onChange={event => setCash(event.target.value)} />
        <span className="input-hint">Change due {money(Math.max(0, cents(Number(cash)) - cents(total)) / 100, currency)}</span></label>
        : <p className="input-hint">Confirm after the customer’s {methods[method]} payment succeeds on your payment device.</p>}
      <button className="primary wide" disabled={busy || (method === 'CASH' && !validCash)}>
        {busy ? 'Saving sale…' : 'Confirm payment'} <ArrowRight size={18} /></button>
    </form>
  </Dialog>
}

export function ShiftDialog({ closing, shift, currency, busy, failure, close, submit }: {
  closing: boolean; shift?: Shift | null; currency: string; busy: boolean; failure: string; close: () => void;
  submit: (amount: number, note: string) => void
}) {
  return <Dialog title={closing ? 'Close shift' : 'Open shift'} close={close} busy={busy}>
    <form className="form-stack" onSubmit={event => {
      event.preventDefault()
      const values = new FormData(event.currentTarget)
      submit(Number(values.get('amount')), String(values.get('note') ?? ''))
    }}>
      {closing && shift && <div className="payment-total"><span>Expected cash</span><strong>{money(shift.expectedCash, currency)}</strong></div>}
      {failure && <Notice>{failure}</Notice>}
      <label>{closing ? 'Counted cash' : 'Opening cash'}<input name="amount" type="number" min="0" step="0.01" inputMode="decimal"
        required defaultValue={closing ? undefined : '0.00'} placeholder="0.00" /></label>
      {closing && <label>Note <small>Optional</small><input name="note" maxLength={500} placeholder="Add a reconciliation note" /></label>}
      <button className="primary wide" disabled={busy}>{busy ? 'Saving…' : (closing ? 'Close shift' : 'Open shift')}<ArrowRight size={18} /></button>
    </form>
  </Dialog>
}
