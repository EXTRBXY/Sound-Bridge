# Версии, сборка и обновления

Версию задаёт [app/build.gradle.kts](../app/build.gradle.kts). Первая версия для GitHub Releases использует `versionName = "0.1.0"` и `versionCode = 4`. В каждом следующем релизе увеличивайте оба значения. Имя версии состоит из трёх чисел, например `0.1.1`. Android использует растущий `versionCode` для обновления поверх предыдущей установки.

Debug APK доступен в артефакте `SoundBridge-debug` в GitHub Actions после успешных проверок ветки или pull request. Подписанный `SoundBridge.apk` и его `SoundBridge.apk.sha256` публикует workflow `Android release` для тега `v<versionName>`. Workflow проверяет подпись APK и совпадение версии в APK с тегом. Оба workflow запускают wrapper через Bash и ставят SDK-пакет `platforms;android-37.0`.

## Один раз настроить подпись

1. Создайте отдельное хранилище PKCS#12 для SoundBridge. JDK запросит пароль. Сохраните файл и пароль в резервной копии.

   ```powershell
   $soundBridgeKeystore = Join-Path $env:USERPROFILE 'soundbridge-release.p12'
   if (Test-Path -LiteralPath $soundBridgeKeystore) {
       throw "Хранилище уже существует. Проверьте его командой keytool -list."
   }
   keytool -genkeypair -storetype PKCS12 -keystore $soundBridgeKeystore -alias soundbridge -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=SoundBridge'
   ```

   Если файл уже создан, проверьте пароль и наличие ключа с alias `soundbridge`. Введите пароль, который использовали при создании именно этого файла.

   ```powershell
   $soundBridgeKeystore = Join-Path $env:USERPROFILE 'soundbridge-release.p12'
   keytool -list -storetype PKCS12 -keystore $soundBridgeKeystore -alias soundbridge
   ```

   Если пароль утерян и этот ключ ещё не использовался для выпуска, создайте новое хранилище под другим именем. Укажите его путь в `$soundBridgeKeystore` при генерации и кодировании в Base64. Для уже выпущенного APK найдите исходный ключ и пароль в резервной копии. Этот ключ нужен для установки обновлений поверх.

2. Откройте **Settings → Secrets and variables → Actions** в репозитории `EXTRBXY/Sound-Bridge` и создайте три **Repository secrets**.

   | Имя | Значение |
   | --- | --- |
   | `RELEASE_STORE_BASE64` | Файл хранилища в Base64 одной строкой. Команда ниже копирует строку в буфер обмена. |
   | `RELEASE_STORE_PASSWORD` | Пароль PKCS#12. Этот пароль открывает хранилище и ключ. |
   | `RELEASE_KEY_ALIAS` | `soundbridge`, если использовали указанную команду. |

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes($soundBridgeKeystore)) | Set-Clipboard
   ```

Для всех следующих версий используйте то же хранилище и alias. Первая установка подписанного APK после debug-сборки потребует удалить debug-приложение из-за другой подписи. Удаление сбрасывает выбор наушников и может потребовать заново добавить плитки. Следующие релизные APK устанавливаются поверх с сохранением данных.

## Выпустить версию

1. Отправьте изменения в основную ветку и проверьте результат workflow `Android checks`.
2. Поставьте тег на коммит с соответствующей версией. Для первого релиза используйте `v0.1.0`.

   ```powershell
   git tag v0.1.0
   git push origin v0.1.0
   ```

3. Проверьте успешный запуск `Android release` и наличие обоих файлов в GitHub Releases. Установите `SoundBridge.apk` для первого запуска.

## Как приложение обновляется

Релизная сборка проверяет последний стабильный релиз публичного репозитория `EXTRBXY/Sound-Bridge` при открытии и каждые 30 минут на активном главном экране. После успешного запроса следующая автоматическая проверка состоится не раньше чем через 23,5 часа. «Проверить обновления» выполняет запрос сразу. «Позже» скрывает приглашение для этой версии, а карточка версии сохраняет кнопку установки. В debug-сборке видно только номер версии.

После нажатия «Установить обновление» приложение скачивает APK в локальный кэш и сверяет SHA-256, имя пакета, имя версии и растущий `versionCode`. Если Android просит разрешение на установку приложений из этого источника, SoundBridge открывает настройки и после выдачи разрешения передаёт скачанный APK системному установщику. Пользователь подтверждает установку, Android проверяет подпись.
