# Инициализация PostgreSQL

1. `001_create_roles.sh` создаёт `docshare_app` и `docshare_rebac`, используя пароли из окружения.
2. `002_create_schemas.sql` создаёт принадлежащие этим ролям схемы.
3. `003_create_app_tables.sql` создаёт пять таблиц под ролью `docshare_app`.
4. `004_create_authz_tables.sql` создаёт таблицу отношений под ролью `docshare_rebac`.

Официальный образ выполняет скрипты из `/docker-entrypoint-initdb.d` при инициализации пустого каталога данных. Том PostgreSQL 18 монтируется в `/var/lib/postgresql`. Перезапуск сохраняет данные и созданные роли. Команда `down -v` удаляет локальный том и все данные в нём.
