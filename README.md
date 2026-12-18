# CoinHabit backend

В Windows откройте корень проекта в Android Studio, запустите Docker Desktop и выполните в PowerShell `powershell.exe -File .\scripts\start.ps1`. Для существующих томов сначала восстановите прежний `.env`. Все API доступны через NGINX на http://127.0.0.1:8080. Порты сервисов ниже внутренние.


Три сервиса Kotlin / Spring Boot: auth (8080), habits (8081), savings и цели (8082).
Инфраструктура: PostgreSQL 17 и RabbitMQ. SMTP необязателен.

- [Запуск на Windows и миграция](docs/WINDOWS_SETUP.md)
- [API авторизации для Android](docs/AUTH_API.md)
- [Принятые решения и ограничения](docs/AUTH_DECISIONS.md)
- [Запуск тестов](docs/TESTING.md)
