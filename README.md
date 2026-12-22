# DocShare Guard

DocShare Guard — веб-приложение для совместной работы с документами. При входе сервис оценивает риск и при необходимости запрашивает подтверждение в Telegram. Для каждой операции с файлом или папкой сервис авторизации проверяет отношения между пользователем, группами и объектом.

## Основные возможности

| Раздел | Возможности |
|---|---|
| Учётная запись | Регистрация, привязка Telegram, вход, подтверждение попытки и завершение текущего сеанса |
| Файловое пространство | Личная корневая папка, навигация, поиск в текущей папке, создание и удаление пустых вложенных папок |
| Документы | Загрузка до 25 МиБ, скачивание, переименование и логическое удаление. По умолчанию доступны PDF, PNG и JPEG с проверкой расширения и сигнатуры |
| Управление доступом | Просмотр владельца, прямых и наследуемых разрешений, выдача и отзыв прямого доступа у пользователей и групп |
| Группы | Создание, переименование, добавление и исключение участников |
| Журнал безопасности | Фильтры по периоду и типу события, постраничный просмотр, подробности решения и причины риска при наличии |

Для работы с существующими группами и получателями прав в Java API используйте их UUID.

## Архитектура системы

```mermaid
flowchart LR
    UI["React в браузере"] -->|"/api/v1 через Vite"| Java["Java · Spring Boot"]
    Java -->|"HTTP /v1 · X-Service-Token"| Go["Go · ReBAC"]
    Java -->|"JDBC · app"| DB[("PostgreSQL")]
    Go -->|"pgx · authz"| DB
    Java -->|"Содержимое документов"| Files[("Том docshare_files")]
    Java -->|"Bot API"| TG["Telegram"]
    TG -->|"HTTPS webhook"| Java
    TG -.->|"getUpdates"| Adapter["Локальный polling-адаптер"]
    Adapter -.->|"Локальный webhook"| Java
```

Браузер работает с Java через прокси на том же источнике. Java управляет сеансами, метаданными, файлами и аудитом. Go хранит отношения в схеме `authz` и принимает решения о доступе. У сервисов разные роли PostgreSQL. Порт Go доступен только в сети Compose. Для доставки обновлений Telegram выбирают один из двух путей на схеме.

## Технологический стек

| Технология | Назначение |
|---|---|
| React 19.3.0, TypeScript 5.9.3, React Router 7.18.8, Lucide React 1.94.0 | Интерфейс, типизация, маршрутизация и иконки |
| Node.js 26, Vite 8.4.2 | Сборка frontend, локальный сервер и прокси |
| Java 21, Spring Boot 4.2.0, Spring Security, Maven 3.9.11 | REST API, аутентификация, сеансы, интеграция с Telegram и Go |
| Go 1.27.0 по `go.mod`, 1.27.4 в Docker | Вычисление прав и управление отношениями |
| PostgreSQL 18.7 | Данные приложения, сеансы, журнал и граф отношений |
| Docker Compose v2 | Локальный стенд, изолированные демонстрационные данные и приёмочные тесты |
| Playwright | Автоматическая проверка интерфейса в разных браузерах |

## Безопасность

### Адаптивная аутентификация

Пароли хешируются с помощью BCrypt. После регистрации пользователь получает ограниченный сеанс на 15 минут для привязки Telegram. Этот сеанс не открывает файлы. При входе Java учитывает устройство, IP-адрес, время и историю попыток.

| Баллы риска | Решение |
|---|---|
| Менее 30 | Обычный вход |
| 30–69 | Telegram number matching. В браузере отображается число, в боте нужно выбрать его из трёх вариантов за 120 секунд |
| От 70 | Блокировка попытки без выдачи сеанса |

При запросе MFA доступ открывается только после правильного ответа связанного аккаунта и успешного завершения попытки. Без привязки пройти MFA нельзя.

### Сеансы и запросы

- Java проверяет подпись access JWT и активность сеанса. Access JWT действует 15 минут. Refresh-токен меняется при обновлении, срок семейства ограничен 30 днями от входа. Повторное использование токена отзывает семейство.
- Токены передаются в cookie с `HttpOnly` и `SameSite=Lax`, при HTTPS также с `Secure`. Клиент не сохраняет их в браузерных хранилищах и не повторяет refresh автоматически после ошибки.
- Для изменяющих запросов, включая загрузку файлов, клиент получает CSRF-контекст через `GET /api/v1/auth/csrf` и передаёт заголовок вместе с cookie. Telegram webhook проверяет отдельный секрет.

### Права и аудит

ReBAC учитывает владельца, прямые назначения, членство в группах и связи с родительскими папками. `viewer` разрешает чтение, `editor` — также изменение. Наследуемое разрешение отзывают у источника. После исключения из группы доступ может сохраниться по другому основанию.

Если Go недоступен, Java отклоняет операции, требующие проверки прав, с HTTP 503 (fail closed). Журнал безопасности доступен только `SECURITY_ADMIN`. Результат проверки прав определяет сервер.

## Структура репозитория

| Путь | Содержимое |
|---|---|
| [frontend/](frontend/) | React-приложение, API-адаптеры, моки, тесты и отчёты |
| [backend-java/](backend-java/) | Внешний API, Spring Security, Telegram, документы, группы и аудит |
| [rebac-go/](rebac-go/) | Внутренний API авторизации, модель отношений и загрузчик демоданных |
| [database/init/](database/init/) | Упорядоченные SQL-файлы 001–012 |
| [infra/](infra/) | Конфигурация Docker Compose |
| [docs/](docs/) | Архитектура, контракты, инструкции по Telegram и приёмке |

## Требования к окружению

Для запуска из корня репозитория нужны Git, Docker Engine или Docker Desktop и Docker Compose v2 с поддержкой `--wait` и профилей. Для локальных сборок вне контейнеров нужны JDK 21, Go 1.27 и Node.js 26 с npm. Maven доступен через Wrapper. Команды ниже рассчитаны на POSIX-оболочку.

Для реального MFA необходимы бот и доступ к Telegram Bot API. Локальный адаптер дополнительно требует Python 3.9+ с `fcntl` на Linux или macOS.

## Подготовка окружения и запуск

### 1. Создайте локальный файл конфигурации

Если `.env` уже существует, сохраните его и сверьте параметры с [.env.example](.env.example). Для нового окружения выполните `cp .env.example .env` или `Copy-Item .env.example .env` в PowerShell.

Замените все `change_me_*` независимыми случайными значениями из букв латинского алфавита, цифр, `_` и `-`. Не публикуйте файлы окружения и вывод Compose с раскрытыми значениями.

| Переменные | Настройка |
|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | База и учётная запись для начальной настройки PostgreSQL |
| `APP_DB_PASSWORD`, `REBAC_DB_PASSWORD` | Разные пароли ролей Java и Go. Изменение файла не меняет пароли в существующей БД |
| `REBAC_SERVICE_TOKEN`, `REBAC_TIMEOUT` | Общий секрет Java и Go и время ожидания ответа, по умолчанию 1500 мс |
| `DOCSHARE_UPLOAD_TYPES` | Разрешённые MIME-типы через запятую |
| `FRONTEND_PORT`, `JAVA_PORT`, `POSTGRES_PORT` | Порты хоста, по умолчанию 5173, 8080 и 5432 |

Дополнительные переменные поддерживаются [Compose](infra/docker-compose.yml), но отсутствуют в шаблоне. Добавьте их в `.env` по назначению.

| Переменная | Значение |
|---|---|
| `DOCSHARE_JWT_KEY` | Ключ подписи в Base64, минимум 32 случайных байта до кодирования. Без него Java создаёт временный ключ при каждом запуске |
| `DOCSHARE_SECURITY_ADMINS` | UUID администраторов безопасности через запятую. По умолчанию список пуст |
| `APP_TIME_ZONE` | Часовой пояс оценки времени входа, по умолчанию `UTC` |
| `TELEGRAM_BOT_NAME`, `TELEGRAM_BOT_TOKEN`, `TELEGRAM_WEBHOOK_SECRET` | Имя без `@`, токен бота и отдельный секрет доставки обновлений |

Frontend обращается к относительному пути `/api/v1`. В Compose адрес прокси задаёт `DOCSHARE_BACKEND=http://backend-java:8080`. Изменение внешнего `JAVA_PORT` не требует правки `VITE_API_BASE_URL` из шаблона.

### 2. Проверьте конфигурацию и состояние базы

```sh
docker compose --env-file .env -f infra/docker-compose.yml config --quiet
```

Для пустого тома PostgreSQL автоматически выполнит SQL-файлы при первом запуске. Переходите к шагу 3.

**Для существующего тома** остановите запись данных, запустите PostgreSQL и сделайте резервную копию вне репозитория. Дамп БД не содержит файлов из тома `docshare_files`.

```sh
docker compose --env-file .env -f infra/docker-compose.yml up -d --wait postgres
docker compose --env-file .env -f infra/docker-compose.yml exec -T postgres sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > "$HOME/docshare-$(date +%Y%m%d-%H%M%S).dump"
docker compose --env-file .env -f infra/docker-compose.yml exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\dn" -c "\dt app.*" -c "\dt authz.*"'
```

Проверьте успешность дампа и сверьте схему с [инструкцией по миграциям](database/README.md). Применяйте только недостающие файлы по порядку. Следующая команда подходит **только для базы с применёнными 001–008 и отсутствующими 009–012**.

```sh
docker compose --env-file .env -f infra/docker-compose.yml exec -T postgres sh -c '
  cd /docker-entrypoint-initdb.d &&
  psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
    -f 009_add_sessions.sql -f 010_add_telegram_binding.sql \
    -f 011_login_attempt_reason.sql -f 012_add_login_challenges.sql'
```

### 3. Запустите сервисы

```sh
docker compose --env-file .env -f infra/docker-compose.yml up -d --build --wait
docker compose --env-file .env -f infra/docker-compose.yml ps
```

Откройте [веб-интерфейс](http://localhost:5173). Java доступна на `http://localhost:8080`, PostgreSQL — на `127.0.0.1:5432`. При других портах используйте значения из `.env`. В Compose интерфейс обслуживает сервер разработки Vite.

### 4. Проверьте готовность и логи

```sh
curl -i http://localhost:8080/health/live
curl -i http://localhost:8080/health/ready
docker compose --env-file .env -f infra/docker-compose.yml exec rebac-go curl -i http://127.0.0.1:8081/health/live
docker compose --env-file .env -f infra/docker-compose.yml exec rebac-go curl -i http://127.0.0.1:8081/health/ready
docker compose --env-file .env -f infra/docker-compose.yml logs --tail 100
```

На изолированном стенде можно проверить отказ БД. Выполните `docker compose --env-file .env -f infra/docker-compose.yml stop postgres` и повторите запросы. Ожидается 200 для `live` и 503 для `ready`. После `docker compose --env-file .env -f infra/docker-compose.yml start postgres` дождитесь восстановления `ready` до 200.

Для остановки используйте `docker compose --env-file .env -f infra/docker-compose.yml down`. Повторный запуск выполняется по шагу 3. Флаг `-v` удаляет тома базы и документов, поэтому для обычной остановки его применять нельзя.

## Настройка Telegram

Создайте бота через [BotFather](https://t.me/BotFather). Заполните три переменные `TELEGRAM_*` из таблицы выше. Для `TELEGRAM_WEBHOOK_SECRET` используйте случайную строку из 1–256 символов `A–Z`, `a–z`, `0–9`, `_` и `-`. После изменения `.env` примените настройки командой `docker compose --env-file .env -f infra/docker-compose.yml up -d --wait backend-java`.

### Стенд с публичным HTTPS

Зарегистрируйте через `setWebhook` публичный HTTPS-адрес обработчика `POST /api/v1/telegram/webhook` и передайте `TELEGRAM_WEBHOOK_SECRET` как `secret_token`. Проверьте доставку через `getWebhookInfo`. Публикуйте только маршрут обработчика. Подробности приведены в [инструкции по Telegram](docs/telegram.md).

### Локальная демонстрация без публичного HTTPS

Если в рабочей копии есть `scripts/telegram_polling.py`, можно использовать отдельный адаптер. Скрипт не входит в отслеживаемые Git файлы и не запускается через Compose. Он читает корневой `.env` и требует Java на `127.0.0.1:8080`.

```sh
python3 scripts/telegram_polling.py --check
python3 scripts/telegram_polling.py
```

Первая команда проверяет Telegram и Java. Вторая запускает `getUpdates`, если webhook не настроен. Адаптер передаёт сообщения и ответы кнопок локальному обработчику с секретным заголовком и продвигает offset после успешного ответа Java.

При активном webhook адаптер остановится. Только для согласованного переключения тестового бота выполните `python3 scripts/telegram_polling.py --disable-webhook`. Команда отключает webhook без удаления очереди и запускает polling. Для остановки нажмите `Ctrl+C`. Чтобы вернуть доставку по HTTPS, заново зарегистрируйте webhook.

### Проверка привязки

Зарегистрируйте нового пользователя, откройте одноразовую ссылку и нажмите **Start** в боте в течение регистрационного сеанса. При следующем входе с оценкой 30–69 выберите в Telegram число с экрана браузера. До подтверждения файловое пространство должно оставаться закрытым.

## Демонстрационные данные

Создайте отдельный `.env.demo` из `.env.example` и замените служебные секреты. Установите `POSTGRES_DB=docshare_demo` и разные `DEMO_OWNER_PASSWORD` и `DEMO_READER_PASSWORD` длиной 12–72 байта. Если основной стенд работает параллельно, выберите другие свободные порты для всех трёх опубликованных сервисов.

```sh
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml up -d --build --wait
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml --profile demo run --rm --build demo-seed
```

Загрузчик создаёт пользователей `demo-owner` и `demo-reader`, личные папки, группу `Demo editors` и файл `Shared demo/welcome.pdf`. Он проверяет наследование группового права и запрет доступа к чужому личному корню. Повторный запуск сохраняет первоначальные пароли. У демопользователей нет привязки Telegram. Для проверки MFA зарегистрируйте отдельную учётную запись.

## Тестирование и результаты проверок

### Сборка и тесты модулей

```sh
(cd backend-java && ./mvnw -B -ntp verify)
(cd backend-java && ./mvnw -Dtest=RebacClientTest test)
(cd rebac-go && go test ./... && go build ./...)
(cd frontend && npm ci && npm run typecheck && npm run build && node --test tests/*.mjs)
```

На Windows используйте `.\mvnw.cmd` из `backend-java`. `RebacClientTest` проверяет запросы Java к локальному HTTP-серверу, служебный заголовок, отказы и тайм-ауты. Для интеграционных тестов Go задайте `REBAC_TEST_DATABASE_URL` на отдельную тестовую базу с применёнными SQL-файлами.

Для локальной разработки с Java выполните `cd frontend && npm ci && npm run dev`. Для автономной проверки интерфейса после установки зависимостей запустите из `frontend/` команду `VITE_MOCK_AUTH=true VITE_MOCK_FILES=true npm run dev`. Моки включаются явно в режиме разработки и исключаются из сборки. Инструкция по запуску Playwright приведена в [отчёте о браузерах](frontend/docs/browser-compatibility.md).

### Приёмочные тесты Compose

После загрузки демоданных выполните в отдельном проекте `docshare-demo` следующие команды. Второй прогон проверяет запрет операций при недоступном Go. После него запустите Go, даже если проверка завершилась ошибкой.

```sh
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml --profile acceptance run --rm --build api-acceptance
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml stop rebac-go
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml --profile acceptance run --rm -e DOCSHARE_TEST_GO_STATE=stopped api-acceptance
docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml start rebac-go
```

Для остановки демонстрационного стенда выполните `docker compose --env-file .env.demo -p docshare-demo -f infra/docker-compose.yml down`.

### Зафиксированные результаты от 22.12.2026

| Проверка | Результат и границы проверки |
|---|---|
| Frontend | Проверка типов и сборка прошли, 26 тестов выполнены успешно |
| Playwright с моками | 12 успешных прогонов в Chromium, Firefox, WebKit и установленном Chrome при ширине 375, 768 и 1280 px |
| Браузер и Java | В Chromium, Firefox и WebKit проверены регистрация, отказ при дубликате, CSRF, ограничение доступа к корню и получение ссылки Telegram |
| Java и Compose | Прошли 33 выбранных теста Java. В Compose прошли три проверки при доступном Go и одна при остановленном. В серверных сценариях использованы тестовый Principal или имитация Telegram |
| Приёмочные испытания | Пройдены регистрация нового пользователя, проверка повторной регистрации и запуск чистого стенда. Ещё 11 сценариев проверены на уровне сервера |

## Техническая документация

| Тема | Материалы |
|---|---|
| Устройство системы | [Архитектура](docs/architecture/overview.md), [модель отношений](docs/rebac/tuple-model.md) |
| Контракты | [Внешний Java API](docs/contracts/java-api.md), [внутренний Go API](docs/contracts/rebac-api.md), [проверки состояния](docs/contracts/health-api.md) |
| Эксплуатация | [Инициализация и миграции PostgreSQL](database/README.md), [Telegram](docs/telegram.md) |
| Приёмка | [Сценарии и условия запуска](docs/acceptance.md), [матрица T-01–T-25](frontend/docs/acceptance-matrix.md), [браузерная совместимость](frontend/docs/browser-compatibility.md) |

## Команда и зоны ответственности

| Участник | Зона ответственности |
|---|---|
| Ангелина Литвина | Frontend, инфраструктура проекта, интеграция и тестирование |
| Язгуль Хасаншина | Аутентификация, оценка риска и Telegram MFA |
| Савелий Рожнов | Go ReBAC, модель и вычисление прав доступа |
| Вадим Ден | Java API документов и групп, интеграция с ReBAC, серверная инфраструктура |
