# SoundBridge

Android-клиент для управления режимами окружающего звука Sony WH-1000XM6. Управление наушниками работает без интернета. Основной экран MVP использует Jetpack Compose и Material 3. Экран и две плитки Quick Settings управляют наушниками через общий Bluetooth Classic RFCOMM-канал. Целевая конфигурация — WH-1000XM6 и ColorOS 17. Результаты аппаратных проверок отмечаются в [TESTING.md](docs/TESTING.md).

## Сборка

Нужны JDK 17, Android SDK Platform 37.0 и Build Tools 36.0.0. Задайте `ANDROID_HOME` либо укажите SDK в локальном `local.properties`. Используйте Gradle Wrapper 9.8.1. Идентификатор приложения — `io.github.extrbxy.soundbridge`, минимальный Android — 12 (API 31).

```powershell
.\gradlew.bat check :app:assembleDebug
```

На macOS/Linux используйте `bash ./gradlew check :app:assembleDebug`. Команда запускает ktlint, локальные JUnit-тесты и Android Lint, затем собирает APK в `app/build/outputs/apk/debug/app-debug.apk`. `ktlintFormat` исправляет форматирование Kotlin. GitHub Actions выполняет те же проверки и сохраняет debug APK в артефакте `SoundBridge-debug`. Тег версии запускает сборку подписанного APK для GitHub Releases. [Настройка подписи и выпуск версии](docs/RELEASE.md)

## Запуск

1. Установите debug APK и выполните обычное сопряжение WH-1000XM6 в Android. Для установки с компьютера можно использовать `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Откройте SoundBridge, выберите наушники и разрешите доступ к устройствам поблизости. После чтения режима можно выбрать один из трёх вариантов. Экран показывает состояние управляющего канала и время последнего завершённого переключения.
3. Откройте «Плитки быстрых настроек» и добавьте нужные плитки. На Android 13 и выше это можно сделать из приложения. На Android 12 откроется инструкция для редактора быстрых настроек. «SoundBridge» переключает режимы по кругу. «Режимы SoundBridge» сворачивает шторку и открывает окно с тремя круглыми кнопками. Подсветка показывает подтверждённый режим.
4. Для проверки передачи управления используйте «Открыть Sony Sound Connect». После возврата нажмите «Вернуть управление SoundBridge» для нового подключения и чтения режима.

PoC удерживает сессию, пока открыт экран приложения, окно выбора режима или хотя бы одна плитка слушает обновления системы. Начатая операция может завершиться после закрытия последнего из этих элементов. Статус аппаратных проверок указан в [TESTING.md](docs/TESTING.md).

## Документация

- [Архитектура и правила расширения](docs/ARCHITECTURE.md)
- [План разработки](docs/IMPLEMENTATION_PLAN.md)
- [Исследование и лицензии](docs/RESEARCH.md)
- [Протокол Sony WH-1000XM6](docs/PROTOCOL.md)
- [Тестирование](docs/TESTING.md)
- [Версии, подпись и обновления](docs/RELEASE.md)
- [Изменения](CHANGELOG.md) и [сторонние компоненты](THIRD_PARTY_NOTICES.md)
