import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'

type Props = { title: string; icon: LucideIcon; children: ReactNode }

export default function Placeholder({ title, icon: Icon, children }: Props) {
  return (
    <>
      <h1>{title}</h1>
      <section>
        <Icon size={36} strokeWidth={1.6} />
        {children}
      </section>
    </>
  )
}
