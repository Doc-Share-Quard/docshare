import { useAuth } from '../hooks/useAuth'
import Countdown from './Countdown'

export default function TelegramBinding() {
  const { binding, BindingBot, busy, startBinding, checkBinding } = useAuth()
  if (binding.kind === 'linked') return <p className="linked" role="status">Telegram привязан</p>
  return (
    <div className="binding" aria-busy={busy}>
      {binding.kind === 'waiting' ? <>
        <strong role="status">Ожидаем привязки</strong>
        <p>Откройте Telegram и подтвердите привязку в чате с ботом. Затем проверьте статус.</p>
        <Countdown expiresAt={binding.expiresAt} />
        {BindingBot && <BindingBot check={checkBinding} busy={busy} />}
        <button disabled={busy} onClick={checkBinding}>Проверить статус</button>
      </> : <>
        {binding.kind === 'unlinked' && <p>Telegram не привязан. Подключите его для подтверждения входа.</p>}
        {binding.kind === 'expired' && <p role="alert">Срок привязки истёк. Начните заново.</p>}
        {binding.kind === 'error' && <p role="alert">Не удалось привязать Telegram. Попробуйте ещё раз.</p>}
        <button className="primary" disabled={busy} onClick={startBinding}>
          {busy ? 'Подождите…' : 'Привязать Telegram'}
        </button>
      </>}
    </div>
  )
}
