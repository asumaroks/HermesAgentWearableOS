# Подпись и публичные адреса

Новый upload key создан локально вне Git checkout: `../signing/hermes-wear-upload.jks`, alias `hermes-wear-upload`. Сертификат: `../signing/upload-certificate.pem`. Копия ключа и защищённого пароля находится в `../signing/backup`. Эти файлы не должны попадать в Git, Actions artifacts или публичный архив исходников.

Пароль `../signing/password.dpapi` защищён Windows DPAPI и открывается только в контексте текущего пользователя Windows. Копия этого файла не заменяет переносимый резервный пароль: до переустановки Windows владелец должен перенести пароль в свой менеджер паролей и сохранить keystore на отдельном носителе. Не пересылайте пароль в чат.

Публичный SHA-256 сертификата upload key: `D1:23:C2:70:2B:18:20:07:06:4D:B3:FD:94:8C:B2:EF:51:97:96:8A:01:B1:89:1F:84:1C:F6:2B:E8:DE:8A:C2`. Срок сертификата: 6 октября 2026 — 21 февраля 2054. Это upload key, а не app signing certificate Google Play.

Для локальной сборки PowerShell:

```powershell
$signingDirectory = Resolve-Path ../signing
$protectedPassword = Get-Content (Join-Path $signingDirectory 'password.dpapi') | ConvertTo-SecureString
$credential = [System.Net.NetworkCredential]::new('', $protectedPassword)
$env:HERMES_KEYSTORE = Join-Path $signingDirectory 'hermes-wear-upload.jks'
$env:HERMES_KEY_ALIAS = 'hermes-wear-upload'
$env:HERMES_STORE_PASSWORD = $credential.Password
$env:HERMES_KEY_PASSWORD = $credential.Password
$env:HERMES_PRIVACY_URL = 'https://asumaroks.github.io/HermesAgentWearableOS/'
$env:HERMES_REPORT_URL = Read-Host 'Действующий HTTPS URL приёмника /v1/reports'
$env:HERMES_SUPPORT_EMAIL = Read-Host 'Публичный email поддержки'
./gradlew :app:bundleRelease
Remove-Item Env:HERMES_STORE_PASSWORD, Env:HERMES_KEY_PASSWORD
```

Адрес Pages выше предполагаемый: пока Pages не включён и политика не опубликована, он не является действующим URL. Не загружайте сборку с неработающими адресами. Подпись upload key отличается от debug: не удаляйте debug-приложение с авторизованных часов ради локального release-теста. Play App Signing подписывает доставляемые APK своим app signing key.

## GitHub Pages

Репозиторий приватный. GitHub Pages для приватного репозитория зависит от плана аккаунта. Не меняйте видимость всего репозитория ради политики. Workflow `Publish privacy policy` публикует только `docs/google-play/site`, запускается вручную и отклоняет незаполненный шаблон. В настройках Pages требуется источник GitHub Actions. Заполните публичное имя, контакт, условия журналов и резервных копий в шаблоне, сохраните окончательную политику как `docs/google-play/site/index.html`, затем запустите workflow и проверьте адрес без авторизации.

## Приёмник жалоб

6 октября 2026 GitHub API отклонил включение Pages для текущего приватного репозитория: `Your current plan does not support GitHub Pages for this repository` (HTTP 422). Требуется подходящий тариф либо отдельно согласованный публичный репозиторий политики. Исходный приватный репозиторий не переводился в публичный.

GitHub Pages обслуживает статические файлы и не запускает Python HTTP-сервис. Код приёмника остаётся в этом репозитории: `companion/publisher_reports.py`. Запускать на сервере отдельно от Hermes:

```sh
python3 companion/publisher_reports.py --database /var/lib/hermes-reports/reports.sqlite3 --host 127.0.0.1 --port 8091
```

HTTPS reverse proxy должен направлять `POST /v1/reports` на loopback, ограничивать тело до 96 KiB, частоту запросов и время ожидания. Не публикуйте SQLite, не журналируйте тело запроса; определите сроки журналов прокси и резервных копий. Сервис сохраняет только выбранный ответ, причину, версию, дату и номер жалобы. Автоматически удаляет записи старше 30 дней при приёме и каждый час. Издатель должен регулярно обрабатывать жалобы и обеспечивать безопасность AI сервера.

Удаление по номеру:

```sh
python3 companion/publisher_reports.py --database /var/lib/hermes-reports/reports.sqlite3 --delete-receipt НОМЕР
```

После развёртывания проверьте HTTPS, отправку из приложения, подтверждение номера, отказ при ошибке сервера и удаление записи. Не используйте GitHub PAT в клиенте для создания Issues.
