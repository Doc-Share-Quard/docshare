const sections = [
  { title: 'Документы и папки', description: 'работа с документами и папками' },
  { title: 'Доступ и безопасность', description: 'управление доступом и настройки безопасности' },
  { title: 'Профиль пользователя', description: 'данные учётной записи ' },
]

export default function App() {
  return (
    <main>
      <header>
        <h1>DocShare Guard</h1>
        <p>Корпоративное пространство для документов</p>
      </header>
      <div className="sections">
        {sections.map(({ title, description }) => (
          <section key={title}>
            <h2>{title}</h2>
            <p>{description}</p>
          </section>
        ))}
      </div>
    </main>
  )
}
