import { useEffect, useState } from 'react'

export default function Countdown({ expiresAt }: { expiresAt: number }) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])
  const seconds = Math.max(0, Math.ceil((expiresAt - now) / 1000))
  return <p role="timer">Осталось {Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</p>
}
