# Gravador por Voz

App Android (Kotlin) que escuta o microfone continuamente em um serviço em primeiro
plano (tipo `microphone`) com wake lock, funcionando mesmo em modo de descanso (Doze).

## Comportamento

- Detecção de voz por RMS usando `AudioRecord` (16 kHz, mono, PCM 16-bit).
- Limiar de RMS ajustável na tela principal (100–10000), persistido em `SharedPreferences`.
- Ao detectar som acima do limiar por 400 ms, inicia a gravação com `MediaRecorder`
  (AAC, 44,1 kHz, MPEG-4) em `.m4a`.
- Encerra a gravação após 6 s de silêncio contínuo e volta a escutar.
- Arquivos salvos em `files/recordings/` (armazenamento interno do app).
- A tela principal mostra o nível RMS atual e o resumo das gravações.

## Stack

- Gradle Kotlin DSL, AGP 8.5.2, Kotlin 1.9.24
- minSdk 26, targetSdk 34, compileSdk 34

## Build

```bash
./gradlew assembleDebug
```

## Permissões

- `RECORD_AUDIO` — captura de áudio
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MICROPHONE` — serviço em primeiro plano
- `POST_NOTIFICATIONS` — notificação do serviço (Android 13+)
- `WAKE_LOCK` — mantém a CPU ativa durante o Doze
