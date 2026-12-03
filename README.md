# Sentinel — guardião invisível

App Android (Kotlin) de segurança pessoal. O Sentinel **não grava nada** por conta própria:
ele apenas **aciona o gravador nativo do Android** quando detecta um sinal de perigo e
coordena a resposta de emergência.

## Como funciona

1. **Escuta ambiente** (`ListeningService`): serviço em primeiro plano (tipo `microphone`)
   com wake lock monitora o RMS do microfone continuamente (16 kHz, mono, PCM 16-bit).
2. **Detecção de grito**: som muito acima do limiar por 600 ms (RMS ≥ 3× o limiar de voz e
   ≥ 1200) é tratado como grito/pedido de socorro — não como fala comum.
3. **Análise de ameaça** (`ThreatAnalyzer`): após o grito, o microfone é liberado e uma
   janela curta de reconhecimento de fala (pt-BR, preferência por modo offline) procura
   palavras de perigo: *socorro, me ajuda, polícia, assalto, me solta, não me mata*…
   - Grito (35–50 pts) + palavras graves (40 pts cada) geram uma pontuação.
   - **≥ 70 pts** → escada completa de emergência.
   - **40–69 pts** → gravador nativo + SMS com localização + rastreamento.
   - **< 40 pts** → apenas registrado no log.
4. **Escada de emergência** (`EmergencyManager`):
   - Inicia o **gravador nativo** (`RECORD_SOUND_ACTION` ou pacotes conhecidos — o app
     nunca grava áudio próprio e não armazena nada).
   - Abre a tela de **contagem regressiva de 5 s em tela cheia** (visível na tela de
     bloqueio) com botão **CANCELAR** — evita ligações falsas.
   - Se não cancelada: **discagem automática** para o número de emergência (padrão 190),
     **SMS com link de localização** para os contatos de confiança e início do
     **rastreamento**.
5. **Rastreamento** (`TrackingService`): serviço em primeiro plano (tipo `location`) que
   envia a posição por SMS aos contatos a cada 60 s, com ação de parada na notificação.
6. **Orientação da vítima** (`GuidanceActivity`): instruções práticas (assalto, agressão,
   roteiro para a ligação policial) com botões de ligar, enviar localização e abrir o
   gravador.
7. **Botão de pânico** no app: aciona a escada completa imediatamente.

## Permissões (todas pedidas com consentimento explícito na primeira ativação)

| Permissão | Uso |
|---|---|
| `RECORD_AUDIO` | escuta ambiente do serviço de guarda |
| `CALL_PHONE` | discagem automática do número de emergência |
| `SEND_SMS` | SMS automático com localização |
| `ACCESS_FINE_LOCATION` | link de localização nos SMS e rastreamento |
| `FOREGROUND_SERVICE_MICROPHONE` / `_LOCATION` | escuta e rastreamento em segundo plano |
| `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT` | notificações, Doze e alerta em tela cheia |

## Avisos importantes

- **Ligações automáticas para 190**: as centrais de emergência pedem cautela com chamadas
  automatizadas; a contagem regressiva cancelável reduz o risco, mas revise a régua de
  pontuação antes de usar em produção e considere oferecer "só SMS" como padrão.
- **Reconhecimento de fala**: a qualidade do modo offline varia por aparelho; sem
  reconhecimento disponível, a escada cai para o critério de grito isolado.
- **Privacidade**: o app não armazena áudio, texto ou localização localmente — tudo é
  enviado direto aos contatos escolhidos pelo usuário.

## Stack

- Gradle Kotlin DSL, AGP 8.5.2, Kotlin 1.9.24
- minSdk 26, targetSdk 34, compileSdk 34

## Build

```bash
./gradlew assembleDebug
```
