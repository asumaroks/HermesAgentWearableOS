# Проверка восстановления — 2026-10-06

## Проверено локально

JDK 23, Gradle 8.13, Android SDK 35, круглый Wear OS Android 11/API 30 эмулятор `HermesWear_API30`, 320×320, density 240, `ro.emulator.circular=true`. Использовался только `emulator-5554`; подключённый посторонний планшет не изменялся.

Финальный запуск `:core:test :app:assembleDebug :app:lintDebug :app:connectedDebugAndroidTest` завершился `BUILD SUCCESSFUL`. 17 JVM тестов, 6 Python tests, 1 JavaScript QR validation и 2 Android UI сценария прошли. Android lint: 0 errors; остаются предупреждения о новых версиях зависимостей, стиле API/Modifier и сохранённых upstream исходниках.

JVM проверки используют настоящий loopback HTTP/WebSocket: разрешённые адреса, отсутствие credentials в QR/URL, prefix proxy, TLS/redirect policy, OAuth state, реальные JSON-RPC ответы, ошибки и disconnect, скрытая история, inflight, pending approval, отмена, разделение interim и сохранение delta при пустом завершении. Android UI fixture проверяет подключение, отправку/stream, choices approvals, модель `name/arg`, rewrite по `row_id`, исходный сервер для credentials, пересоздание Activity, отмену device Job, reconnect с durable session и нативный PTY вывод/ввод/resize.

На эмуляторе отсутствует системный WebView (`webviewupdate` service unavailable). Восстановленный xterm вариант вызывал ошибку, поэтому финальный экран терминала использует нативный Termux TerminalEmulator и Canvas без WebView. Upstream Java sources сохранены без изменения комментариев. JNI/local shell не запускаются; терминал сервера подключается через `/api/pty`.

Снимки финального сценария: [подключение](screenshots/connect.png), [вход](screenshots/token.png), [чат](screenshots/chat.png), [approval](screenshots/approval.png), [сессии](screenshots/sessions.png), [терминал](screenshots/terminal.png).

Проверена регистрация optional plugin с реальными `tui_gateway.contracts` из локального Hermes commit `d3b25b52ad1318c526bdb259b600eeca3d5f38e6`: `wear_location`, `wear_camera`, `wear_screen` и `device.*`. Исходники установленного Hermes не изменялись. Остальные проверки companion — самостоятельные тесты в репозитории.

Debug APK SHA-256: `1a3c9832d6070dd24dd0656956bd543070028545f23b20fe0d54f38d2103bb91`.

## Не проверено в живой среде

Нет авторизованного доступного Dashboard с моделью и целевых физических часов. Не подтверждены реальное выполнение модели, конкретный OAuth-провайдер, долгий фон на физическом устройстве, voice/QR/camera/MediaProjection на целевых часах, живой image vision вызов companion. Серверные API сверены с исходниками, но fixture не заменяет такой приёмочный тест. Приложение не публиковалось в Google Play; production signing key не предоставлен.

Для приёмки: установить debug APK на часы, подключить ваш Dashboard, отправить задачу с tool call и approval, проверить потерю/возврат Wi-Fi, attachment, модели, rewrite, terminal. Для device tools отдельно установить companion, включить toolset и проверить согласие/отказ/отмену и системные разрешения. Особенности камеры/браузера/STT/TTS зависят от оснащения часов.

GitHub workflow проверяет JVM, companion, QR, сборку и lint на Linux и сохраняет APK. Android instrumentation выполнялся локально; в этом workflow он не запускается.

Дополнительные регрессии: незавершённый ввод токена очищается при смене сервера; рисование терминала ограничено его областью. Обе проверки сначала воспроизвели ошибки, затем прошли после исправлений, включая проверку пикселей кнопки возврата.


## Дополнительная живая проверка

Позднее в тот же день реальный Dashboard и физические часы стали доступны. Native PKCE с basic login, ответ модели и восстановление входа/истории после остановки процесса подтверждены: [docs/live-dashboard.md](live-dashboard.md). Это уточняет первоначальные ограничения выше; остальные живые функции ещё требуют проверки.

