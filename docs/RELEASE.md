# Версии, сборка и обновления

Версию задаёт [app/build.gradle.kts](../app/build.gradle.kts). Версия 0.1.1 использует `versionCode = 5` и постоянный ID `io.github.extrbxy.soundbridge`. В каждом следующем релизе увеличивайте оба значения. Имя версии состоит из трёх чисел, например `0.1.2`. Android использует растущий `versionCode` для обновления поверх предыдущей установки.

Debug APK доступен в артефакте `SoundBridge-debug` в GitHub Actions после успешных проверок ветки или pull request. Подписанный `SoundBridge.apk` и его `SoundBridge.apk.sha256` публикует workflow `Android release` для тега `v<versionName>`. Workflow проверяет сертификат подписи и совпадение версии в APK с тегом. Оба workflow запускают wrapper через Bash и ставят SDK-пакет `platforms;android-37.0`.

## Настроить ключ 0.1.1 в GitHub

Откройте **Settings → Secrets and variables → Actions** в репозитории `EXTRBXY/Sound-Bridge`. Замените значение `RELEASE_STORE_BASE64` строкой из нового хранилища PKCS#12. Команда копирует её в буфер обмена.

```powershell
$soundBridgeSigningPath = Join-Path $env:USERPROFILE 'SoundBridge-release-signing'
$soundBridgeKeystore = Join-Path $soundBridgeSigningPath 'soundbridge-release.p12'
[Convert]::ToBase64String([IO.File]::ReadAllBytes($soundBridgeKeystore)) | Set-Clipboard
```

После сохранения `RELEASE_STORE_BASE64` выполните следующую команду в той же сессии PowerShell. Она копирует пароль для `RELEASE_STORE_PASSWORD` из защищённого файла Windows.

```powershell
$soundBridgeCredential = Import-Clixml -LiteralPath (Join-Path $soundBridgeSigningPath 'credential.clixml')
$soundBridgeCredential.GetNetworkCredential().Password | Set-Clipboard
```

Значение `RELEASE_KEY_ALIAS` — `soundbridge`. Для всех следующих релизов с новым ID используйте это же хранилище. Для резервной копии сохраните PKCS#12 и пароль в менеджере паролей. Windows привязывает зашифрованный `credential.clixml` к текущему компьютеру и учётной записи.

Android устанавливает 0.1.1 отдельно от `dev.soundbridge.poc`. После установки заново выберите наушники и добавьте плитки. Следующие релизные APK с новым ID и тем же ключом устанавливаются поверх с сохранением данных.

## Выпустить версию

1. Отправьте изменения в основную ветку и проверьте результат workflow `Android checks`.
2. Поставьте тег на коммит с соответствующей версией. Для первого релиза нового пакета используйте `v0.1.1`.

   ```powershell
   git tag v0.1.1
   git push origin v0.1.1
   ```

3. Проверьте успешный запуск `Android release` и наличие обоих файлов в GitHub Releases. Установите `SoundBridge.apk` для первого запуска.

## Как приложение обновляется

Релизная сборка обращается к `EXTRBXY/Sound-Bridge` при открытии и каждые 30 минут на активном главном экране. Для проверки приложению нужен публично доступный GitHub Release. Приватный репозиторий доступен через GitHub после входа в аккаунт. После успешного запроса следующая автоматическая проверка состоится не раньше чем через 23,5 часа. «Дополнительные настройки → Обновления приложения → Проверить обновления» (если раздел обновлений не закреплён) выполняет запрос сразу. «Позже» скрывает приглашение для этой версии, а карточка версии сохраняет кнопку установки. В debug-сборке видно только номер версии.

После нажатия «Установить обновление» приложение скачивает APK в локальный кэш и сверяет SHA-256, имя пакета, имя версии и растущий `versionCode`. Если Android просит разрешение на установку приложений из этого источника, SoundBridge открывает настройки и после выдачи разрешения передаёт скачанный APK системному установщику. Пользователь подтверждает установку, Android проверяет подпись.
