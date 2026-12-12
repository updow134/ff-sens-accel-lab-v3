# ff-sens-accel-lab — Módulo de Telemetria Passiva e Ciclo Humanizado

Este pacote organiza os arquivos nativos (**C++17 / JNI**), classes **Kotlin** e layout de integração para o `ff-sens-accel-lab`, mantendo **leitura diagnóstica passiva** do processo e uma **máquina de estados humanizada** (`TRACKING` -> `CRITICAL_SUSTAIN` -> `POST_ELIM_DECAY`) acionada pelo movimento e gesto de duplo toque no HUD.

## Estrutura incluída
- `app/CMakeLists.txt`: configuração CMake com C++17 e `liblog`.
- `app/src/main/cpp/ffsens_engine.h` e `native_bridge.cpp`: leitura passiva de `/proc/<pid>/status` e `/proc/<pid>/maps`, detecção de reversão de direção e ciclo humanizado de sustentação/decaimento.
- `app/src/main/java/com/updow134/ffsenslab/NativeBridge.kt`: ponte JNI alinhada com as assinaturas nativas.
- `app/src/main/java/com/updow134/ffsenslab/HudOverlayController.kt`: controle do HUD flutuante com arrasto e gesto (`onDoubleTap`) para disparar o decaimento gradual.
- `app/src/main/java/com/updow134/ffsenslab/TelemetryMonitorService.kt`: serviço em foreground com verificação periódica passiva.
- `app/src/main/java/com/updow134/ffsenslab/MainActivity.kt` e `app/src/main/res/layout/activity_main.xml`: tela inicial com permissão de overlay e prévia de telemetria.
- `.github/workflows/android-build.yml`: workflow base para GitHub Actions.
