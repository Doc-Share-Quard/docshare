# DocShare Guard

DocShare Guard объединяет Java API документов, Spring Security, Telegram MFA и Go ReBAC.
Веб-интерфейс поддерживает регистрацию, привязку, вход, подтверждение и выход. Для операций
с документами и группами используйте [Java API](docs/contracts/java-api.md). Перед запуском
с существующим томом примените [миграции](database/README.md) до 012 включительно.

## Стек

Java 21, Spring Boot 4.2.0, Maven Wrapper с Maven 3.9.11, Go 1.27.4, React 19.3.0, TypeScript 5.9, Vite 8.4.2, Node.js 26, PostgreSQL 18.7 и Docker Compose v2.

## Структура

| Каталог | Назначение |
|---|---|
| `backend-java/` | Spring Boot, health API, тесты |
| `rebac-go/` | Go, health API, тесты |
| `frontend/` | Стартовая страница React |
| `infra/` | Docker Compose |
| `database/` | SQL-инициализация PostgreSQL |
| `docs/` | Архитектура, контракты, tuple model |

## Требования

Git, Docker Engine или Docker Desktop и Docker Compose v2. Для сборки вне Docker нужны JDK 21, Go 1.27.4 и Node.js 26.

## Подготовка окружения

Из корня репозитория выполните `cp .env.example .env`. В PowerShell используйте `Copy-Item .env.example .env`. Замените значения `change_me_*` случайными локальными секретами из символов `[A-Za-z0-9_-]`. Compose передаёт один `REBAC_SERVICE_TOKEN` обоим сервисам. Если порт на хосте занят, задайте свободный порт в соответствующей переменной. Если изменили `JAVA_PORT`, согласуйте с ним `VITE_API_BASE_URL`.

## Запуск

```sh
docker compose --env-file .env -f infra/docker-compose.yml up --build
```

## Адреса по умолчанию

| Сервис | Адрес |
|---|---|
| Frontend | http://localhost:5173 |
| Java | http://localhost:8080 |
| Go | `http://rebac-go:8081` внутри сети Compose |
| PostgreSQL | `localhost:5432`, база `docshare_guard` |

## Health endpoints

```sh
curl -i http://localhost:8080/health/live
curl -i http://localhost:8080/health/ready
docker compose --env-file .env -f infra/docker-compose.yml exec rebac-go curl -i http://127.0.0.1:8081/health/live
docker compose --env-file .env -f infra/docker-compose.yml exec rebac-go curl -i http://127.0.0.1:8081/health/ready
```

## Состояние, логи и база

```sh
docker compose --env-file .env -f infra/docker-compose.yml ps
docker compose --env-file .env -f infra/docker-compose.yml logs --tail 100
docker compose --env-file .env -f infra/docker-compose.yml exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\dn" -c "\dt app.*" -c "\dt authz.*"'
```

Для проверки отказа выполните `docker compose --env-file .env -f infra/docker-compose.yml stop postgres` и повторите четыре запроса. Liveness должен остаться HTTP 200, readiness должен перейти на HTTP 503. Выполните `docker compose --env-file .env -f infra/docker-compose.yml start postgres` и проверьте восстановление readiness до HTTP 200.

## Остановка и повторный запуск

```sh
docker compose --env-file .env -f infra/docker-compose.yml down
```

После остановки повторите команду запуска. Скрипты инициализации выполняются только для пустого каталога данных.

## Полный сброс БД и файлов

**Следующая команда удаляет локальные тома PostgreSQL и файлового хранилища.**

```sh
docker compose --env-file .env -f infra/docker-compose.yml down -v
```

## Проверки модулей

```sh
(cd backend-java && ./mvnw clean package)
(cd rebac-go && go test ./... && go build ./...)
(cd frontend && npm ci && npm run typecheck && npm run build)
```

## Демонстрационные данные

Создайте `.env.demo` на основе `.env.example`. Укажите отдельную базу `POSTGRES_DB=docshare_demo`, заполните служебные секреты и задайте разные пароли `DEMO_OWNER_PASSWORD` и `DEMO_READER_PASSWORD` длиной от 12 до 72 байт. Для стенда используется отдельный Compose-проект. При параллельном запуске основного стенда задайте свободные порты в `.env.demo`.

```sh
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml up --build --wait
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml --profile demo run --rm --build demo-seed
```

Сервис создаёт demo-owner, demo-reader, личные папки, группу Demo editors и Shared demo/welcome.pdf.
Он проверяет наследование группового права и отказ на личный корень. Повторный запуск
сохраняет первоначальные пароли. Для MFA зарегистрируйте новый профиль через интерфейс.

## Telegram и приёмка

[Инструкция по Telegram](docs/telegram.md) описывает настройку webhook и проверку привязки.

[Сценарий приёмки](docs/acceptance.md) содержит шаги демонстрации и матрицу испытаний.

## Проверка Java → Go

В каталоге `backend-java` запустите `./mvnw -Dtest=RebacClientTest test` (в Windows — `.\mvnw.cmd -Dtest=RebacClientTest test`). Тесты поднимают локальный HTTP-сервер и проверяют JSON и служебный заголовок, разрешение, отказ, ошибку и тайм-аут. Тесты Go запускаются командой `go test ./...` из `rebac-go`. Для тестов Go с PostgreSQL задайте `REBAC_TEST_DATABASE_URL` на отдельную тестовую базу с применёнными SQL-файлами.

[Java API](docs/contracts/java-api.md) · [Внутренний Go API](docs/contracts/rebac-api.md)

Для защищённых операций Java проверяет JWT и активную сессию. Журнал доступен с ролью
SECURITY_ADMIN. Регистрация вызывает FolderService.createPersonalRoot в транзакции создания
пользователя. Настройки ключей, администраторов и CSRF приведены в [контракте](docs/contracts/java-api.md).

## Операции с папками и документами

| Метод и путь | Действие |
|---|---|
| `GET /api/v1/folders/root` | Получить личную корневую папку |
| `GET /api/v1/folders/{id}/children` | Показать элементы, для которых Go разрешил чтение |
| `POST /api/v1/folders/{id}/children` | Создать папку из JSON с полем `name` |
| `POST /api/v1/folders/{id}/documents` | Загрузить multipart-поле `file` размером до 25 МиБ |
| `DELETE /api/v1/folders/{id}` | Удалить пустую вложенную папку |
| `GET /api/v1/documents/{id}/download` | Скачать содержимое |
| `PATCH /api/v1/documents/{id}` | Переименовать документ |
| `DELETE /api/v1/documents/{id}` | Пометить документ удалённым |
| `PUT /api/v1/objects/{type}/{id}/access/{relation}/{subjectType}/{subjectId}` | Выдать viewer или editor пользователю или группе |
| `DELETE /api/v1/objects/{type}/{id}/access/{relation}/{subjectType}/{subjectId}` | Отозвать конкретное право |

Разрешённые форматы загрузки задаёт `DOCSHARE_UPLOAD_TYPES`. По умолчанию принимаются PDF, PNG и JPEG по расширению и сигнатуре. Приложение хранит размещение объектов для списка и проверки пустой папки. Все решения о доступе вычисляет Go по своему графу отношений.

## Команда

Язгуль Хасаншина, Ангелина Литвина, Савелий Рожнов, Вадим Ден.

[Репозиторий команды](https://github.com/Doc-Share-Quard/docshare)
