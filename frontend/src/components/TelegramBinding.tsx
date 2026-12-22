import { useAuth } from '../hooks/useAuth'
import Countdown from './Countdown'

export default function TelegramBinding() {
  const { binding, bindingError, BindingBot, busy, startBinding, checkBinding } = useAuth()
  if (binding.kind === 'waiting' && binding.url) return (
    <div className="binding">
      <a href={binding.url} target="_blank" rel="noopener noreferrer">Открыть Telegram</a>
      <p>Нажмите Start в чате с ботом. После подтверждения вернитесь сюда и войдите в систему.</p>
      <Countdown expiresAt={binding.expiresAt} />
      <button disabled={busy} onClick={startBinding}>Заменить одноразовую ссылку</button>
    </div>
  )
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
        {binding.kind === 'error' && <p role="alert">{bindingError || 'Не удалось привязать Telegram. Попробуйте ещё раз.'}</p>}
        {(BindingBot || binding.kind !== 'expired') && <button className="primary" disabled={busy} onClick={startBinding}>
          {busy ? 'Подождите…' : 'Привязать Telegram'}
        </button>}
      </>}
    </div>
  )
}
