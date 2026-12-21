# Database initialization

Init-файлы выполняются официальным образом PostgreSQL из `/docker-entrypoint-initdb.d` в лексикографическом порядке при создании пустого каталога данных.

1. `001_create_roles.sql` создаёт роли `docshare_app` и `docshare_rebac`, используя пароли из переменных окружения `APP_DB_PASSWORD` и `REBAC_DB_PASSWORD`.
2. `002_create_schemas.sql` создаёт схемы `app` и `authz` и назначает владельцев.
3. `003_create_app_tables.sql` создаёт таблицы приложения под ролью `docshare_app`.
4. `004_create_authz_tables.sql` создаёт таблицу отношений авторизации под ролью `docshare_rebac`.
5. `005_fix_owner_subject_constraint.sql` устанавливает ограничение модели, согласно которому владельцем объекта может быть только пользователь.

Том PostgreSQL 18 монтируется в `/var/lib/postgresql`. Перезапуск контейнера сохраняет данные и созданные роли. Init-файлы автоматически не выполняются повторно, если каталог данных уже инициализирован.

**Важно:** `docker compose down -v` удаляет том PostgreSQL вместе с данными. Не используйте эту команду для обычного перезапуска проекта.