import { respond, simulateBinding } from './service'
export { service } from './service'

export function Bot({ number }: { number: string }) {
  const choices = [number, String(Number(number) % 90 + 10), String((Number(number) + 1) % 90 + 10)].sort()
  return (
    <fieldset>
      <legend>Тестовый бот Telegram</legend>
      {choices.map(value => (
        <button key={value} onClick={() => respond(value)}>{value}</button>
      ))}
      <button onClick={() => respond('denied')}>Отклонить</button>
      <button onClick={() => respond('blocked')}>Блокировка</button>
      <button onClick={() => respond('expired')}>Истекло</button>
    </fieldset>
  )
}

export function BindingBot({ check, busy }: { check: () => void; busy: boolean }) {
  function choose(result: 'linked' | 'expired' | 'error') {
    simulateBinding(result)
    check()
  }
  return (
    <fieldset disabled={busy}>
      <legend>Тестовый бот Telegram</legend>
      <button onClick={() => choose('linked')}>Подтвердить привязку</button>
      <button onClick={() => choose('expired')}>Срок истёк</button>
      <button onClick={() => choose('error')}>Ошибка</button>
    </fieldset>
  )
}
