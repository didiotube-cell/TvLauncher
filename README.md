# Meu Launcher (Android TV / Google TV)

Launcher leve para Android TV: lista os apps instalados de verdade, mostra o logo de cada um,
hora, data e Wi-Fi no topo, e tem a tela **Personalizar**.

## Como gerar o APK (sem instalar nada no PC)
1. Crie um repositório no GitHub e envie **todo o conteúdo** desta pasta (incluindo `.github` e `app`).
2. Abra a aba **Actions** > **Gerar APK**. Ele roda sozinho a cada envio (ou clique em *Run workflow*).
3. Quando terminar (uns 3-5 min), abra a execução e baixe **launcher-apk** em *Artifacts*.
4. Para ter um link direto de download (bom para o app Downloader da TV): crie uma *tag* `v1.0`;
   o APK aparece em **Releases**.

## Instalar na TV
- Pelo app **Downloader** (cole o link do APK da Release), ou
- Por ADB: `adb connect IP_DA_TV` e depois `adb install app-release.apk`.

## Usar
- Setas: navegar. **OK**: abrir o app. **Segurar OK** (ou botão Menu): abrir **Personalizar**.
- **Personalizar**: trocar a imagem do app (arquivo ou URL), remover a imagem, mover o app na lista,
  ligar/desligar a luz ambiente e definir como launcher padrão.

## Launcher padrão
- **Android TV comum (Sony, TCL, Philips, Shield...)**: use "Definir como launcher padrão" ou aperte Home
  e escolha "Sempre".
- **Chromecast com Google TV**: o Google não deixa trocar pelo menu. Opções:
  1. (mais segura) app **Button Mapper**: remapeie o botão Home para abrir "Meu Launcher".
  2. (avançada, risco de travar o boot em alguns aparelhos) via ADB:
     `adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx`
     `adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith`
     Para desfazer, use `pm enable` nos mesmos dois pacotes.
