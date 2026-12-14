# RoadLive — projeto Android (Kotlin + Compose)

Status honesto: **esqueleto compilável em grande parte, mas NÃO testado** (não há Android SDK nem dashcam neste ambiente).
Espere ajustes de compilação na primeira abertura no Android Studio.

## O que está implementado (código real)
| Módulo | Arquivo |
|---|---|
| A Rede dupla Wi-Fi+4G | network/DualNetworkManager.kt |
| A RTSP com auto-reconexão | network/RtspPlayerController.kt |
| B GPS real + geocodificação | location/TelemetryService.kt, ReverseGeocoder.kt |
| E Editor HUD (arrastar, redimensionar, pinça, guias, olho) | hud/HudEditorScreen.kt, HudModels.kt |
| D Perfis de áudio FFmpeg | audio/AudioProfile.kt |
| G Pipeline offline (concat + overlay + áudio) | offline/OfflineCompiler.kt |
| C Alertas Pix via notificações, QR | pix/PixNotificationListener.kt, offline/QrUtil.kt |
| H Logs, crash handler, exportação, manual HTML | diagnostics/AppLog.kt, assets/manual/index.html |

## O que falta (precisa de trabalho + teste em aparelho)
1. **Live RTMP** (`stream/StreamService.kt`): `connectAndStream()` é `TODO`. Requer ligar RTSP→Surface→GL→RootEncoder, com HUD como filtro. É a parte mais complexa.
2. **Login OAuth YouTube/Twitch** (AppAuth está nas dependências; fluxo não escrito; exige criar credenciais no Google Cloud/Twitch).
3. **Telas**: aba Ao vivo (preview RTSP + botões), aba Offline (seletor SAF + progresso), perfis de câmera em Room, QR Pix na UI ao vivo, mini-mapa MapLibre ao vivo, chat.
4. **Hilt**: `DualNetworkManager` está anotado, mas falta um `@Module` p/ OkHttp; `MainActivity` ainda não injeta nada.
5. **Acesso HTTP/FTP à dashcam** (listar/importar clipes) — a DDPAI usa protocolo proprietário; precisa ser mapeado.
6. **ONNX/Spleeter** para separação de voz melhor que filtros.
7. O manual cita IPs DDPAI como ponto de partida — **confirme a URL RTSP real** da Mini Pro 2K; não pude verificar.

## Avisos importantes
- **FFmpegKit**: o projeto oficial (arthenica) foi arquivado e os binários removidos do Maven. Use um fork mantido ou compile o AAR e coloque em `app/libs/`. Variante `full-gpl` torna o APK **GPL**; considere a variante `min`/LGPL se for distribuir.
- **Música protegida**: filtros reduzem, não garantem remoção. Plataformas podem aplicar Content ID mesmo assim.
- **Google Play**: `ACCESS_BACKGROUND_LOCATION` e `NotificationListenerService` exigem justificativa. Para uso próprio/sideload não há problema.
- **Android 14+**: serviço de localização em foreground exige permissão concedida antes de iniciar.
- Sem simuladores: sem fix, o app mostra "Sinal GPS Fraco/Perdido" e não grava pontos no log.

## Compilar e gerar APK assinado
1. Instale Android Studio (Ladybug ou mais novo) com JDK 17. Abra a pasta `roadlive/`.
2. Coloque o AAR do FFmpegKit em `app/libs/` e ajuste imports se o fork mudar o pacote.
3. Sync Gradle e corrija erros pendentes.
4. Teste em aparelho: Run ▶ com o celular em depuração USB.
5. Crie a keystore (uma vez):
   `keytool -genkey -v -keystore roadlive.jks -keyalg RSA -keysize 2048 -validity 10000 -alias roadlive`
6. Crie `keystore.properties` na raiz:
   ```
   storeFile=/caminho/roadlive.jks
   storePassword=...
   keyAlias=roadlive
   keyPassword=...
   ```
7. **Build > Generate Signed App Bundle / APK > APK > release**, ou `./gradlew assembleRelease`.
   Saída: `app/build/outputs/apk/release/app-release.apk`. Guarde a keystore em local seguro.
