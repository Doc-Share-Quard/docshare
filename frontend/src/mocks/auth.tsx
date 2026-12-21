import { respond } from './service'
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
