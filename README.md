# DeepSeek Agent for Android

APK, в котором живёт AI-агент на DeepSeek. Основан на OpenClaw Android.

## Сборка

1. Открыть `deepseek-android/` в Android Studio
2. Скачать Termux bootstrap в `app/src/main/assets/bootstrap-aarch64.zip`
3. Собрать APK (Build → Build Bundle(s) / APK(s) → Build APK)

## Как работает

1. APK распаковывает Termux-окружение (Linux, sh, apt, Node.js)
2. Запрашивает DeepSeek API key
3. Запускает Node.js сервер с агентом на порту 18923
4. Открывает WebView с чат-интерфейсом

## Структура

```
app/src/main/
├── assets/
│   ├── bootstrap-aarch64.zip
│   ├── agent/                  # Node.js агент
│   │   ├── server.js           # HTTP + WebSocket сервер
│   │   ├── agent.js            # Ядро агента (DeepSeek API)
│   │   ├── tools/index.js      # Инструменты
│   │   └── public/index.html   # Web UI
│   ├── setup-deepseek.sh       # Установка
│   └── web/index.html          # Web UI (альтернатива)
├── java/com/deepseek/agent/
│   ├── MainActivity.kt
│   ├── DeepSeekServerManager.kt
│   ├── DeepSeekForegroundService.kt
│   └── BootstrapInstaller.kt
└── res/
```
