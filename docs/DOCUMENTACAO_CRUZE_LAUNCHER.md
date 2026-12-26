# Cruze Launcher — Documentação Técnica e de Instalação (2DIN OEM / Android 6+)

## 1. Decisão Arquitetural e Compatibilidade com Android 6 (API 23)
- **Tecnologia**: Kotlin nativo + Jetpack Compose (Material 3) com `minSdk = 23` (Android 6.0 Marshmallow).
- **Áudio**: `MediaPlayer` nativo encapsulado em `AndroidMediaPlayerController` + `MusicPlaybackService` (Foreground Service com `AudioFocus` compatível de API 23 até API 36).
- **Persistência**: `Room` (`CruzeDatabase`) para indexação incremental de faixas locais, quarentena segura e metadados da gaveta de apps + `DataStore Preferences` para preferências, atalhos e retomada de posição.
- **Operação 100% Offline e Sem Dados Fictícios**: Nenhuma tela exibe dados de demonstração. Sem conexão OBD-II, GPS ou músicas locais, os campos permanecem vazios ou em estado vazio real.

## 2. Tela Cheia Real (Immersive Sticky), Aparência Dia/Noite e Barra Superior
- **Modo Tela Cheia 2DIN**: `Theme.CruzeLauncher` e `MainActivity` ativam modo imersivo persistente (`FLAG_FULLSCREEN` + `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` e flags legadas no Android 6–10) em `onCreate`, `onResume` e `onWindowFocusChanged`, além de `WindowInsets.safeDrawing` para impedir qualquer sobreposição da barra de status sobre o cabeçalho.
- **Modo Claro Diurno Anti-Ofuscamento**: Em **Configurações > Aparência**, o usuário pode escolher **Escuro**, **Claro (Dia)** (fundo mineral fosco em grafite-névoa para alta legibilidade sob sol sem branco puro ofuscante) ou **Automático (Dia/Noite)**.
- **Esquerda**: Data atual formatada (`14 DE JUNHO`).
- **Centro**: Identificação textual OEM **`CRUZE`** (sem logotipos de imagem).
- **Direita**: Relógio digital 24h com largura tabular.

## 2.1 Biblioteca Musical por Pastas do Pendrive USB & Player OEM
- **Separação Direta pelas Pastas do Pendrive**: A biblioteca abre por padrão em **Pastas do USB**, preservando a hierarquia real de pastas dentro do pendrive (incluindo subpastas como `Rock / Clássicos` e botão direto **Tocar Pasta**).
- **Ignora Memória Interna e Áudios de GPS**: A indexação em `AndroidUsbStorageMonitor` e `LocalMusicLibraryRepository` bloqueia `/storage/emulated/*`, `/sdcard/*` e pastas de voz/GPS (`/igo`, `/sygic`, `/waze`, `/navitel`, `/tts`, `/voice`, `/notifications`, `/alarms`).
- **Detecção USB Multi-camadas**: Varre pontos de montagem removíveis via `StorageManager`, `/storage/*`, `/mnt/*`, `/mnt/media_rw/*`, `/proc/mounts` e oferece seleção manual via Storage Access Framework (`OpenDocumentTree`).
- **Player Repaginado**: Destaque ampliado para a capa do álbum (`HeroArtworkColumn` até `292dp`), deck de controle central sem controle de volume na tela e painel lateral de Fila/Histórico.

## 3. Telemetria Real e Painel de Configuração/Diagnóstico OBD-II
- **Painel Dedicado OBD-II (`Config. OBD-II`)**: Exibe em tempo real cada etapa da conexão (Permissão Bluetooth, Adaptador ligado, Pareamento com o MAC alvo, Canal RFCOMM SPP, Inicialização ELM327), lista de dispositivos pareados selecionáveis, detalhe técnico de falhas e checklist passo a passo do que fazer (com atalho direto às configurações Bluetooth do Android).
- **Compatibilidade Reforçada RFCOMM**: O `Obd2BluetoothAdapter` tenta 3 camadas de conexão direta ao MAC `00:1D:A5:68:98:8C` (SPP seguro, SPP inseguro e fallback direto no canal RFCOMM 1 para centrais Android 6 com SDP limitado).
- Cada aba da tela de **Telemetria** (`Tudo`, `Condução`, `Combustível`, `Motor`, `Ar & Elétrica`, `Diagnóstico`) organiza os widgets proporcionalmente ao espaço da tela (`BoxWithConstraints`), sem rolagem vertical.
1. **Conexão Bluetooth Direta Imediata (Sem Busca)**:
   - Ao iniciar a launcher, `TelemetryRepository` aciona imediatamente `Obd2BluetoothAdapter` visando exclusivamente o MAC **`00:1D:A5:68:98:8C`** via Bluetooth Classic SPP (`00001101-0000-1000-8000-00805F9B34FB`), sem usar `startDiscovery()`.
   - Inicializa o protocolo ELM327 (`ATZ`, `ATE0`, `ATL0`, `ATS0`, `ATSP0`), detecta automaticamente os PIDs suportados pela ECU (`0100`, `0120`, `0140`) e exibe separadamente por categoria na tela **Telemetria**:
     - **Condução**: Velocidade (`010D`), RPM (`010C`), Carga do Motor (`0104`), Posição da Borboleta (`0111`), Avanço de Ignição (`010E`)
     - **Combustível**: Consumo Instantâneo (`km/l` ou `L/100km`), Fluxo de Combustível (`015E` ou derivado de MAF), Nível do Tanque (`012F`), STFT (`0106`), LTFT (`0107`)
     - **Motor e Temperaturas**: Arrefecimento (`0105`), Óleo (`015C`), Ar de Admissão IAT (`010F`), Temperatura Ambiente (`0146`), Tempo Ligado (`011F`)
     - **Ar, Pressão e Elétrica**: Tensão da Bateria (`ATRV`), Tensão ECU (`0142`), MAP (`010B`), MAF (`0110`), Pressão Barométrica (`0133`)
     - **Diagnóstico ECU**: Luz MIL e contagem de códigos DTC (`0101`), Distância com MIL (`0121`)
2. **Velocidade por GPS até a Conexão OBD-II**:
   - Enquanto o adaptador `00:1D:A5:68:98:8C` não conclui a conexão, `GpsSpeedProvider` (`LocationManager.GPS_PROVIDER`) fornece exclusivamente a velocidade em `km/h` (ou `mph`).
   - Assim que o adaptador OBD-II estabelece conexão real, a launcher alterna automaticamente para os dados reais do OBD-II.
   - Sem leitura de OBD-II nem GPS, nenhum valor é exibido.
3. **Outras Fontes Reais Suportadas**:
   - `CanBusTelemetryAdapter` (Barramento CAN)
   - `VendorMcuTelemetryAdapter` (API MCU do fabricante)
   - `BroadcastTelemetryAdapter` (`com.cruze.launcher.VEHICLE_TELEMETRY`)

## 4. Permissões Utilizadas (Privilégio Mínimo)
- `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`) / `READ_MEDIA_AUDIO` (Android 13+): leitura de músicas locais.
- `BLUETOOTH` (`maxSdkVersion="30"`) / `BLUETOOTH_CONNECT` (Android 12+): conexão direta com o MAC `00:1D:A5:68:98:8C` sem escaneamento de dispositivos.
- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`: leitura de velocidade via `GPS_PROVIDER` enquanto o OBD-II conecta.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`: áudio em segundo plano.
- `RECEIVE_BOOT_COMPLETED`: inicialização automática opcional após boot da central.
- `POST_NOTIFICATIONS`: notificação de mídia no Android 13+.

## 5. Como Gerar APK / AAB e Instalar na Central 2DIN
```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:bundleRelease
```
Saída em `app/build/outputs/apk/` e `app/build/outputs/bundle/release/`.
Para instalar na central 2DIN: copie o APK para pendrive FAT32 ou instale via `adb install -r app-release.apk`, pressione **HOME** e selecione **Cruze Launcher > Sempre**. Pareie previamente o adaptador OBD-II `00:1D:A5:68:98:8C` nas configurações Bluetooth do Android se exigido pelo firmware.
