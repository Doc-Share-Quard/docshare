# DocShare Guard

Корпоративное пространство документов. Контрольная точка № 1 от 09.12.2026 — каркас приложения, бизнес-функции ещё не включены.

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

Из корня репозитория выполните `cp .env.example .env`. В PowerShell используйте `Copy-Item .env.example .env`. Замените три значения `change_me_*` случайными локальными паролями из символов `[A-Za-z0-9_-]`. Compose формирует внутренние URL БД. Если порт на хосте занят, задайте свободный порт в соответствующей переменной. Например, `POSTGRES_PORT=15432` меняет только адрес PostgreSQL на хосте. Если изменили `JAVA_PORT`, согласуйте с ним `VITE_API_BASE_URL`.

## Запуск

```sh
docker compose --env-file .env -f infra/docker-compose.yml up --build
```

## Адреса по умолчанию

| Сервис | Адрес |
|---|---|
| Frontend | http://localhost:5173 |
| Java | http://localhost:8080 |
| Go | http://localhost:8081 |
| PostgreSQL | `localhost:5432`, база `docshare_guard` |

## Health endpoints

```sh
curl -i http://localhost:8080/health/live
curl -i http://localhost:8080/health/ready
curl -i http://localhost:8081/health/live
curl -i http://localhost:8081/health/ready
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

## Полный сброс БД

**Следующая команда удаляет локальный том PostgreSQL и все данные в нём.**

```sh
docker compose --env-file .env -f infra/docker-compose.yml down -v
```

## Проверки модулей

```sh
(cd backend-java && ./mvnw clean package)
(cd rebac-go && go test ./... && go build ./...)
(cd frontend && npm ci && npm run typecheck && npm run build)
```

## Следующие контрольные точки

Регистрация, вход, хэширование паролей, JWT и refresh-токены, оценка риска, Telegram, операции с документами, участники групп, выдача и отзыв прав, вычисление ReBAC и наследование, журнал безопасности и административный интерфейс запланированы на последующие этапы. Модель отношений и будущий API описаны в `docs/`.

## Команда

Язгуль Хасаншина, Ангелина Литвина, Савелий Рожнов, Вадим Ден.

[Репозиторий команды](https://github.com/gellita/docshare)
