import { Box, CircleAlert } from 'lucide-react'

export function Brand() {
  return <div className="brand"><span className="brand-mark"><Box size={21} strokeWidth={2.3} /></span><span>Shelf<span className="brand-accent">Sync</span></span></div>
}

export function Notice({ children }: { children: React.ReactNode }) {
  return <div className="notice" role="alert"><CircleAlert size={17} /> <span>{children}</span></div>
}
