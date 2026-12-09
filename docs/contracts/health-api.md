# Health API

Оба маршрута доступны без заголовков авторизации. Ответы передаются в JSON с временем ISO 8601 в UTC. Поле `service` равно `backend-java` либо `rebac-go`.

## GET /health/live

HTTP 200 при работающем HTTP-сервере. Обращений к БД нет.

```json
{"service":"backend-java","status":"UP","timestamp":"2026-12-09T10:00:00Z"}
```

## GET /health/ready

Java выполняет `SELECT 1`, Go выполняет `PingContext`. При успехе ответ HTTP 200.

```json
{"service":"rebac-go","status":"UP","checks":{"postgresql":"UP"},"timestamp":"2026-12-09T10:00:00Z"}
```

При недоступности БД или истечении времени проверки ответ HTTP 503.

```json
{"service":"rebac-go","status":"DOWN","checks":{"postgresql":"DOWN"},"timestamp":"2026-12-09T10:00:00Z"}
```

Детали подключения и исключения в ответы не включаются.
