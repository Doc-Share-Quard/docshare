# Инициализация PostgreSQL

Init-файлы выполняются официальным образом PostgreSQL из `/docker-entrypoint-initdb.d` в лексикографическом порядке при создании пустого каталога данных.

1. `001_create_roles.sql` создаёт роли `docshare_app` и `docshare_rebac`, используя пароли из переменных окружения `APP_DB_PASSWORD` и `REBAC_DB_PASSWORD`.
2. `002_create_schemas.sql` создаёт схемы `app` и `authz` и назначает владельцев.
3. `003_create_app_tables.sql` создаёт таблицы приложения под ролью `docshare_app`.
4. `004_create_authz_tables.sql` создаёт таблицу отношений авторизации под ролью `docshare_rebac`.
5. `005_fix_owner_subject_constraint.sql` устанавливает ограничение модели, согласно которому владельцем объекта может быть только пользователь.
6. `006_add_security_event_context.sql` добавляет объект события, балл риска и коды причин.
7. `007_add_document_deletion.sql` добавляет отметку логического удаления документа.
8. `008_add_folder_placement.sql` добавляет размещение объектов и признак личной корневой папки.
9. `009_add_sessions.sql` создаёт сеансы и историю хэшей refresh-токенов.
10. `010_add_telegram_binding.sql` связывает профиль с числовым ID Telegram.
11. `011_login_attempt_reason.sql` добавляет причину попытки без изменения старых записей.
12. `012_add_login_challenges.sql` хранит состояние MFA для конкретной попытки входа.

Для тома с уже применёнными 001–008 перед запуском обновлённой Java выполните из корня проекта
следующую команду для нужного Compose-проекта. Она не пересоздаёт том и не меняет существующие данные.

```sh
docker compose --env-file .env -f infra/docker-compose.yml exec -T postgres sh -c '
  cd /docker-entrypoint-initdb.d &&
  psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
    -f 009_add_sessions.sql -f 010_add_telegram_binding.sql \
    -f 011_login_attempt_reason.sql -f 012_add_login_challenges.sql'
```

Для более раннего тома сначала примените недостающие миграции 005–008 транзакционно.

```sh
docker compose --env-file .env -f infra/docker-compose.yml exec postgres sh -c 'psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB" -f /docker-entrypoint-initdb.d/005_fix_owner_subject_constraint.sql -f /docker-entrypoint-initdb.d/006_add_security_event_context.sql -f /docker-entrypoint-initdb.d/007_add_document_deletion.sql -f /docker-entrypoint-initdb.d/008_add_folder_placement.sql'
```

Для ранее созданных объектов восстановите размещение из действующих `parent`-отношений перед использованием списка папок. Если миграция 005 обнаружит старые отношения типа `owner` для групп, транзакция откатится. Такие записи нужно согласовать с командой перед повтором.

Том PostgreSQL 18 монтируется в `/var/lib/postgresql`. Перезапуск контейнера сохраняет данные и созданные роли. Init-файлы автоматически не выполняются повторно, если каталог данных уже инициализирован.

**Важно:** `docker compose down -v` удаляет том PostgreSQL вместе с данными. Не используйте эту команду для обычного перезапуска проекта.
