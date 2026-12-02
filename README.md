# Starthelp — Gravador por Voz

App Android (Kotlin) que **não grava nada**: é apenas um mecanismo de acionamento
("start helper") do **gravador nativo do Android**. Escuta o microfone 24h em um
serviço em primeiro plano (tipo `microphone`) com wake lock, mesmo em modo de
descanso (Doze), e quando detecta voz abre o gravador nativo.

## Comportamento

- Detecção de voz por RMS usando `AudioRecord` (16 kHz, mono, PCM 16-bit).
- Limiar de RMS ajustável na tela principal (100–10000), persistido em `SharedPreferences`.
- Ao detectar som acima do limiar por 400 ms, o microfone do serviço é liberado e
  o app tenta **abrir o gravador nativo** (`MediaStore.Audio.Media.RECORD_SOUND_ACTION`,
  com alternativa por pacote: Samsung, Google, MIUI, ColorOS, Oppo, OnePlus...).
- Caminhos de abertura automática, nesta ordem:
  1. "Sobrepor outras janelas" (se concedida);
  2. **Full-screen intent** — notificação que lança o gravador direto na tela,
     mesmo bloqueado (no Android 14+ o Google nega por padrão a apps que não são
     de chamadas/alarme; conceda pelo botão na tela principal ou via ADB:
     `adb shell appops set com.sistemrh.gravador SYSTEM_ALERT_WINDOW allow`).
- Se nenhum caminho estiver disponível, o app posta uma notificação acionável —
  um toque abre o gravador (interação do usuário sempre é permitida).
- Enquanto o gravador nativo usa o microfone, a escuta é suspensa e retomada
  automaticamente quando ele volta a ficar livre (intervalo mínimo de 15 s entre
  acionamentos).
- A tela principal mostra o nível RMS atual, o modo ativo, um botão de teste do
  gravador, um acionamento forçado para diagnóstico e um log das últimas etapas.
- O app não possui gravador próprio nem armazena áudio.

## Stack

- Gradle Kotlin DSL, AGP 8.5.2, Kotlin 1.9.24
- minSdk 26, targetSdk 34, compileSdk 34

## Build

```bash
./gradlew assembleDebug
```

O APK compilado fica na branch `apk` (workflow do GitHub Actions).

## Permissões

- `RECORD_AUDIO` — detecção de voz
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MICROPHONE` — serviço em primeiro plano
- `POST_NOTIFICATIONS` — notificações (Android 13+)
- `WAKE_LOCK` — mantém a CPU ativa durante o Doze
- `SYSTEM_ALERT_WINDOW` / `USE_FULL_SCREEN_INTENT` — abertura automática do gravador
