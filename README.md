# Gravador por Voz

App Android (Kotlin) que escuta o microfone continuamente em um serviço em primeiro
plano (tipo `microphone`) com wake lock, funcionando mesmo em modo de descanso (Doze).

## Comportamento

- Detecção de voz por RMS usando `AudioRecord` (16 kHz, mono, PCM 16-bit).
- Limiar de RMS ajustável na tela principal (100–10000), persistido em `SharedPreferences`.
- Ao detectar som acima do limiar por 400 ms, tenta **abrir o gravador nativo do
  Android** (`MediaStore.Audio.Media.RECORD_SOUND_ACTION`), liberando o microfone
  antes do acionamento. A abertura usa, nesta ordem:
  1. "Sobrepor outras janelas" (se concedida);
  2. **Full-screen intent** (notificação que lança o gravador direto na tela,
     funciona com o aparelho bloqueado — a via usada por apps de alarme;
     no Android 14+, ativar em Notificações do app, se necessário).
- Enquanto o gravador nativo está em uso, a escuta é suspensa e retomada
  automaticamente quando o microfone volta a ficar disponível.
- Se o gravador nativo não puder ser aberto, grava internamente com
  `MediaRecorder` (AAC, 44,1 kHz, MPEG-4) em `.m4a`. O microfone do serviço
  (`AudioRecord`) é liberado antes de cada gravação — captura concorrente não é
  permitida pelo Android e faz o `MediaRecorder` falhar ou gravar silêncio. O fim
  da gravação usa o próprio `MediaRecorder.getMaxAmplitude()` (6 s de silêncio).
- Gravações internas ficam em `files/recordings/` (armazenamento interno do app).
- A tela principal mostra o nível RMS atual, o modo ativo e o resumo das gravações
  internas; há um intervalo mínimo de 15 s entre acionamentos.
- Botão "Testar gravador nativo" abre o gravador do Android na hora (com a escuta
  pausada) para validar o acionamento.

## Permissão de abertura em segundo plano

Para abrir o gravador nativo automaticamente (app em segundo plano), o Android
exige um destes acessos especiais:

1. **Sobrepor outras janelas** — botão na tela principal.
2. **Notificações em tela cheia (full-screen intent)** — no Android 14+ o Google
   nega por padrão a apps que não são de chamadas/alarme; conceda manualmente:
   - pelo botão "Permitir abertura em tela cheia" na tela principal, ou
   - via ADB (sem interface):
     ```bash
     adb shell appops set com.sistemrh.gravador SYSTEM_ALERT_WINDOW allow
     ```

Sem nenhum dos dois, o app registra internamente em `.m4a` como alternativa.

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
