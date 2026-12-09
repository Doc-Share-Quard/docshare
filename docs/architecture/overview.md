# Архитектура первой контрольной точки

```mermaid
flowchart LR
    Browser[Браузер] --> Frontend[React :5173]
    Java[Spring Boot :8080] -->|JDBC, docshare_app| App[(PostgreSQL :5432, app)]
    Go[Go :8081] -->|pgx, docshare_rebac| Authz[(PostgreSQL :5432, authz)]
    Frontend -. будущий REST /api/v1 .-> Java
    Java -. будущий внутренний REST /v1 .-> Go
```

Java предназначен для прикладных функций, Go — для отношений ReBAC. Обе схемы размещены в одном экземпляре PostgreSQL. Docker Compose предоставляет внутреннюю сеть и публикует порты только на loopback хоста. В первой точке React показывает стартовую страницу, а Java и Go независимо проверяют подключение к БД.
