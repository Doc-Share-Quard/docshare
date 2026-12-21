import AuthPanel from './AuthPanel'

const sections = [
  { title: 'Документы и папки', description: 'На следующих этапах здесь появится работа с документами и папками.' },
  { title: 'Доступ и безопасность', description: 'Управление доступом и настройки безопасности появятся на следующих этапах.' },
  { title: 'Профиль пользователя', description: 'Данные учётной записи будут доступны на следующих этапах.' },
]

export default function App() {
  return (
    <main>
      <header>
        <h1>DocShare Guard</h1>
        <p>Корпоративное пространство документов</p>
      </header>
      <AuthPanel />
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
