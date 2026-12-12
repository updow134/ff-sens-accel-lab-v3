# FF Sens & Accel Lab v2 — Leitura de Puxada e Frenagem Adaptativa

Este pacote contém os arquivos base para o módulo de leitura passiva de puxada (`getevent` via `ShizukuShellService`), avaliação de gesto do início ao fim e frenagem progressiva/forte no final da subida (`GestureBrakeEngine` + `jni_bridge.cpp`).

## Arquivos incluídos
- `app/src/main/cpp/jni_bridge.cpp`: cálculo de multiplicador de frenagem no trecho final da subida e adaptação do limiar com base no histórico de gestos.
- `app/src/main/java/com/updow134/ffsenslab/GestureBrakeEngine.kt`: ciclo de vida do gesto (`onTouchDown`, `onTouchMove`, `onTouchUp`, `resetSession`).
- `app/src/main/java/com/updow134/ffsenslab/ShizukuShellService.kt`: leitura passiva de eventos de toque, ajuste dinâmico de `pointer_speed` e restauração automática ao soltar o dedo ou no reset.

## Limites importantes
- O aplicativo monitora apenas o gesto do dedo e ajusta parâmetros do sistema via Shizuku; não lê memória do jogo nem garante que a mira nunca ultrapasse a cabeça do inimigo.
- Alguns dispositivos restringem `getevent` via política SELinux; caso ocorra bloqueio, o reset e a parada forçada continuam disponíveis para restaurar os valores padrão.
