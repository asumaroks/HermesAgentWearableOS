# Проверка живого Dashboard — 2026-10-06

Hermes Wear 0.1.1 на физических Samsung SM-R865F подключён к HTTPS Dashboard. Сервер объявляет version 0.21.5, auth_required, провайдер basic и auth_flows cookie/native_pkce. Headless режим не содержит браузерный UI, но предоставляет нужный API.

## Подтверждено

1. Native PKCE с S256 и проверкой state. Пользователь вводил пароль только в браузерной форме сервера; пароль и токены не копировались в репозиторий или отчёт.
2. Callback loopback часов временно проброшен через ADB на компьютер для браузера. Проброс удалён после входа; временный файл содержал только URL авторизации и удалён тестом.
3. Приложение обменяло одноразовый код на токены, сохранило учётные данные через существующий Android Keystore, получило WebSocket ticket и подключилось к реальному шлюзу.
4. Реальная модель завершила ответ HERMES_WEAR_LIVE_OK на запрос без инструментов. Инструментальный сценарий прошёл за 118 секунд, включая ожидание ручного входа.
5. После force-stop и нового процесса сохранённый вход, соединение и переписка восстановились без пароля. Второй сценарий прошёл за 19 секунд.

[Снимок реального ответа после повторного запуска](screenshots/live-restored.png).

## Повторная проверка

LiveGatewayTest не запускает запросы к живому серверу без явного аргумента liveEndpoint. Метод nativeLoginAndRealReply выполняет вход и один настоящий запрос модели; savedLoginRestoresRealReply требует уже сохранённого входа на тот же адрес, повторно пароль не запрашивает и новую задачу модели не отправляет. Указывать необходимо собственный доверенный HTTPS Dashboard. Часы должны быть разблокированы.

```sh
adb -s WATCH_SERIAL shell am instrument -w -e class 'dev.sumarok.hermeswear.LiveGatewayTest#nativeLoginAndRealReply' -e liveEndpoint https://YOUR_DASHBOARD dev.sumarok.hermeswear.test/androidx.test.runner.AndroidJUnitRunner
adb -s WATCH_SERIAL shell am instrument -w -e class 'dev.sumarok.hermeswear.LiveGatewayTest#savedLoginRestoresRealReply' -e liveEndpoint https://YOUR_DASHBOARD dev.sumarok.hermeswear.test/androidx.test.runner.AndroidJUnitRunner
```

Первый метод сохраняет в private files/live-authorize-url URL PKCE для открытия браузером и ожидает завершения. Для браузера на компьютере необходимо пробросить через adb forward соответствующий loopback порт callback. Пароль вводится человеком в браузере. Перед открытием URL следует проверить HTTPS-host и localhost callback. После входа удалите проброс. Test APK не требуется для обычной работы; после проверки удалён с часов.

WearFlowTest очищает настройки приложения для изолированных фикстур. После настройки живого подключения запускайте эти регрессионные тесты на эмуляторе или отдельном тестовом устройстве, чтобы не потерять сохранённый вход.

## Оставшиеся проверки

Реальные tool calls и approvals, смена модели, PTY команды, вложения, companion vision/device tools, длительный фон, русский STT/TTS и QR на физических часах отдельно не подтверждены этой проверкой. Эти сценарии прежде проверялись с фикстурами там, где описано в предыдущих отчётах; фикстура не заменяет живой вызов.
