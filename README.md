# CoinHabit backend · v1.0.0-rc1

Кандидат для локальной защиты. [Инструкция для Windows](docs/WINDOWS_SETUP.md) · [Что проверяет CI](docs/TESTING.md)

В Windows откройте корень проекта в Android Studio, запустите Docker Desktop и выполните в PowerShell `powershell.exe -File .\scripts\start.ps1`. Для существующих томов сначала восстановите прежний `.env`. Все API доступны через NGINX на http://127.0.0.1:8080. Порты сервисов ниже внутренние.


Четыре сервиса Kotlin / Spring Boot: auth (8080), habits (8081), savings и цели (8082), gamification (8083).
Инфраструктура: PostgreSQL 17 и RabbitMQ. SMTP необязателен.

- [Запуск на Windows и миграция](docs/WINDOWS_SETUP.md)
- [API авторизации для Android](docs/AUTH_API.md)
- [Принятые решения и ограничения](docs/AUTH_DECISIONS.md)
- [Запуск тестов](docs/TESTING.md)

## Границы версии

- При подключении Gamification к имеющейся базе ранее опубликованные события не импортируются автоматически. Для демонстрации используйте новые привычки.
- Рекорды старых игровых записей могут не учитывать прежние восстановления из архива. В Habit границы восстанавливаются по сохранённым событиям.
- Сумма в Habit расчётная. Подтверждённый баланс в Savings и опыт обновляются асинхронно.
- Скопируйте .env и сделайте резервную копию существующих баз перед миграцией. Стенд предназначен для локального запуска.

## Мониторинг на Windows

Для локальной демонстрации нужны Docker Desktop, PowerShell и свободные порты 8080 и 3000.
Сначала выполните обычный запуск через scripts/start.ps1 для подготовки .env.
Затем в том же терминале запустите следующие команды. Сохраните пароль в менеджере паролей.

```powershell
$env:GRAFANA_PASSWORD = [guid]::NewGuid().ToString('N')
$env:GRAFANA_PASSWORD
docker compose -f compose.yaml -f compose.monitoring.yaml up -d --build --wait --wait-timeout 300
```

Откройте [CoinHabit в Grafana](http://127.0.0.1:3000/d/coinhabit) под admin.
При повторном запуске существующего контейнера используйте исходный пароль.
Для проверки нужен Python 3. Скрипт создаёт гостя и одну привычку в текущей базе.

```powershell
py -3 scripts/check_monitoring.py
```

1. Скопируйте Demo trace из терминала. В Explore выберите Tempo и найдите этот Trace ID.
2. Раскройте вызовы Habit и Auth. При создании привычки гостем Habit проверяет сессию в Auth.
3. В Explore выберите Loki и выполните `{service_name="habit-service"} |= "habit.created"`. Сравните trace_id записи с Demo trace.
4. На дашборде посмотрите запросы, задержки, память, очередь и события. Счётчики по логам показывают события за пять минут. Подтверждённый баланс доступен через Savings.

Фоновые публикации Outbox выполняются отдельно. Демонстрация не объединяет исходный HTTP-запрос и последующую публикацию в один trace.
Стенд локальный. Данные телеметрии временные, в логах приложений могут быть идентификаторы.
Для остановки без удаления томов PostgreSQL и RabbitMQ выполните в том же терминале

```powershell
docker compose -f compose.yaml -f compose.monitoring.yaml down
```

## Демонстрация API

После запуска откройте [Swagger UI](http://127.0.0.1:8080/swagger/) или скачайте [OpenAPI JSON](http://127.0.0.1:8080/swagger/openapi.json).

1. Раскройте POST /api/auth/guest, нажмите Try it out и Execute. Скопируйте значение token без кавычек.
2. В Authorize вставьте сам токен и подтвердите. Swagger добавляет Bearer автоматически.
3. Выполните POST /api/habits с массивом из примера. Для демонстрации истории добавьте startDate за несколько дней до сегодняшнего дня.
4. В GET /api/habits скопируйте id. Откройте history и stats, затем POST /api/habits/{id}/relapses с датой вчерашнего дня.
5. Сравните /api/savings/summary и /api/gamification/progress после доставки событий. Обновление асинхронное.
6. Завершите через Authorize → Logout. Сохраните гостевой токен приватно, если хотите вернуться к этим данным.

Спецификация хранится в nginx/openapi.json. При изменении API обновляйте её и пересобирайте nginx.
CI сравнивает пары метод и маршрут с контроллерами и проверяет четыре запроса в браузере.

## Сервер

[Развёртывание в Coolify и переход со старой очереди RabbitMQ](docs/COOLIFY_RU.md)
