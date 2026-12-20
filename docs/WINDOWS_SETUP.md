# Запуск Windows и миграция

## Полный запуск через Docker Desktop

Нужны Git, Docker Desktop с Linux containers / WSL2 и PowerShell. Java/Gradle на Windows
для этого варианта не нужны: образы собираются с Java 25 внутри Docker.

```powershell
git clone https://github.com/pojalustayuidi/coinhabit-backend.git
cd coinhabit-backend
git switch main
powershell.exe -File .\scripts\start.ps1
```

Перед обновлением сохраните исходный .env и резервную копию баз. Для существующего RabbitMQ проверьте [переход со старой очереди](COOLIFY_RU.md#переход-со-старой-очереди).
Скрипт добавляет четыре отсутствующих пароля приложений. Существующие значения оставляет без изменений.
Для запуска без PowerShell заполните в .env все семь секретов независимыми случайными значениями.

Инициализация рассчитана на выделенный PostgreSQL проекта. Она ограничивает CONNECT к четырём
базам и передаёт таблицы postgres из схемы public соответствующим ролям ch_auth, ch_habit,
ch_savings и ch_gamification. Приложения сами выполняют миграции в своей схеме.
Для сторонних клиентов с отдельными ролями потребуется явное разрешение CONNECT.
Администратор postgres сохраняет доступ. При локальном запуске вне Docker укажите
DB_USER и DB_PASSWORD соответствующего приложения.

Файл `.env` исключён из Git и Docker build context. Значения в примере пустые намеренно.

```powershell
docker compose config --quiet
docker compose up -d --build
docker compose ps
docker compose logs --tail=100 auth-service habit-service savings-service
```

Запускаются PostgreSQL, RabbitMQ, идемпотентное создание habit_db/savings_db/gamification_db и все четыре приложения.
Отсутствие SMTP не блокирует запуск, регистрацию и вход. Для локальных писем:

```powershell
docker compose --profile mail up -d --build
```

Mailpit UI: http://localhost:8025. RabbitMQ UI: http://localhost:15672 (пользователь `coinhabit`,
пароль из `.env`). Базы: localhost:15432, пользователь postgres; auth DB — coinhabit_auth.
Если SMTP внешний, заполнить SMTP_HOST/PORT/USERNAME/PASSWORD/AUTH/STARTTLS/STARTTLS_REQUIRED.
VERIFICATION_URL должен быть доступен получателю письма. Для S25+ вместо localhost указать
локальный IP компьютера или использовать `adb reverse tcp:8080 tcp:8080` для открытия ссылки
на телефоне через USB.

Проверка без писем:

```powershell
$body = @{email='tester@example.com'; nickname='Tester'; password='test-password'} | ConvertTo-Json
$auth = Invoke-RestMethod http://localhost:8080/api/auth/register -Method Post -ContentType 'application/json' -Body $body
Invoke-RestMethod http://localhost:8080/api/auth/me -Headers @{Authorization="Bearer $($auth.token)"}
$guest = Invoke-RestMethod http://localhost:8080/api/auth/guest -Method Post
Invoke-RestMethod http://localhost:8080/api/habits -Headers @{Authorization="Bearer $($guest.token)"}
```

Для Android по USB:

```powershell
adb reverse tcp:8080 tcp:8080
```

Все API доступны через http://127.0.0.1:8080. Для эмулятора используйте http://10.0.2.2:8080. Wi-Fi по умолчанию закрыт. /healthz проверяет только NGINX. Контейнеры приложений проверяют ответ 401 на защищённый маршрут без JWT.
Не публикуйте локальный стек напрямую в Интернет. Android-конфигурацию cleartext и base URL
в этом PR не меняем.

Остановка сохраняет данные:

```powershell
docker compose down
```

Для обновления используйте ту же директорию и исходный .env. Сохраните резервную копию баз перед первым переходом. Не меняйте имя проекта Compose, иначе Docker может создать другой набор томов. Команда docker compose down сохраняет именованные тома. Не используйте флаг -v для базы с нужными данными.

Для защиты откройте [Swagger UI](http://127.0.0.1:8080/swagger/). Сценарий демонстрации и запуск Grafana приведены в [README](../README.md).
