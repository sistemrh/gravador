# Gravador por Voz

App Android (Kotlin) que escuta o microfone continuamente em um serviço em primeiro
plano (tipo `microphone`) com wake lock, funcionando mesmo em modo de descanso (Doze).

## Comportamento

- Detecção de voz por RMS usando `AudioRecord` (16 kHz, mono, PCM 16-bit).
- Limiar de RMS ajustável na tela principal (100–10000), persistido em `SharedPreferences`.
- Ao detectar som acima do limiar por 400 ms, **abre o gravador nativo do Android**
  (`MediaStore.Audio.Media.RECORD_SOUND_ACTION`).
  - Requer a permissão "Sobrepor outras janelas" (solicitada na tela principal):
    sem ela o Android bloqueia a abertura de Activity em segundo plano (API 29+).
  - Enquanto o gravador nativo está em uso, a escuta é suspensa e retomada
    automaticamente quando o microfone volta a ficar disponível.
- Se o gravador nativo não estiver disponível (ou a permissão não for concedida),
  grava internamente com `MediaRecorder` (AAC, 44,1 kHz, MPEG-4) em `.m4a`,
  parando após 6 s de silêncio e voltando a escutar.
- Gravações internas ficam em `files/recordings/` (armazenamento interno do app).
- A tela principal mostra o nível RMS atual, o modo ativo e o resumo das gravações
  internas; há um intervalo mínimo de 15 s entre acionamentos.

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
