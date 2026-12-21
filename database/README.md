# Инициализация PostgreSQL

1. `001_create_roles.sh` создаёт `docshare_app` и `docshare_rebac`, используя пароли из окружения.
2. `002_create_schemas.sql` создаёт принадлежащие этим ролям схемы.
3. `003_create_app_tables.sql` создаёт пять таблиц под ролью `docshare_app`.
4. `004_create_authz_tables.sql` создаёт таблицу отношений под ролью `docshare_rebac`.
5. `005_add_security_event_context.sql` добавляет объект события, балл риска, коды причин и индекс по типу и времени.
6. `006_add_document_deletion.sql` добавляет отметку логического удаления документа.
7. `007_add_folder_placement.sql` добавляет размещение элементов и признак личной корневой папки. При переносе ранее созданных элементов заполните размещение из действующих `parent`-отношений до открытия списка папок.

Для существующего тома PostgreSQL выполните дополнительные скрипты с включённым откатом при ошибке:

```sh
docker compose --env-file .env -f infra/docker-compose.yml exec postgres sh -c 'psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB" -f /docker-entrypoint-initdb.d/005_add_security_event_context.sql -f /docker-entrypoint-initdb.d/006_add_document_deletion.sql -f /docker-entrypoint-initdb.d/007_add_folder_placement.sql'
```

Официальный образ выполняет скрипты из `/docker-entrypoint-initdb.d` при инициализации пустого каталога данных. Том PostgreSQL 18 монтируется в `/var/lib/postgresql`. Перезапуск сохраняет данные и созданные роли. Команда `down -v` удаляет локальный том и все данные в нём.
