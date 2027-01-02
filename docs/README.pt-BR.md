# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools é um módulo experimental do Vector que amplia a gravação de tela e capturas de tela no Android padrão e em dispositivos Samsung.

Android 15 (API 35) ou superior · Apenas ARM 64 bits (`arm64-v8a`) · Os APKs assinados mais recentes estão disponíveis no [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou em [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).

## Recursos principais

### Área de gravação e rotação

- Mantém as dimensões iniciais do vídeo e gira a imagem em 90° conforme o dispositivo gira para reduzir tarjas pretas.
- Ignorar giros de 180° funciona de forma independente da correção de tarjas pretas.
- Permite escolher um aplicativo ou janela em **Área a gravar** da Samsung usando um seletor dedicado com recentes, lista completa e busca.
- Permite travar a gravação apenas na janela principal selecionada.

### Áudio

- Ao gravar um aplicativo, escolha entre capturar apenas o áudio daquele app ou o áudio de todo o dispositivo.
- Permite incluir áudio de chamada no áudio interno nos gravadores padrão do Android e da Samsung (desativado por padrão).
- Grava mídia e microfone simultaneamente ou prioriza o microfone no viva-voz, além de permitir ajustar o volume de gravação no Samsung Capture.

### Controles e capturas de tela

- Ajuste separadamente a barra de gravação, a contagem regressiva e o ícone duplicado de espelhamento à direita.
- Mova o indicador de gravação da Samsung para a direita mantendo o toque para parar (modo retrato, desativado por padrão).
- Reduz a aparição dos controles em gravações durante rotações e em capturas consecutivas.
- Permite configurar separadamente a remoção de restrições para capturas de tela e gravações (ambas desativadas por padrão).
- Oculte a barra de captura de tela em jogos ou pule a análise automática logo após a captura.
- **Limitar a análise pós-captura a 10% de CPU** (requer root): limita o processo de análise da Samsung a 10% do tempo total de CPU de todos os núcleos usando monitoramento com backoff econômico sem criar subshells continuamente.
- Mantém o processo de captura do Samsung Capture ou do SystemUI em espera na memória para reduzir o atraso ao capturar (usa mais RAM), com liberação automática opcional de caches de GPU/gráficos via DexKit após fechar a barra.
- As alterações sincronizam com **Configurações personalizadas** do Samsung Capture.

Desde a v0.4.15, o efeito de vidro dos controles é gerenciado pelo [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools), que importa configurações antigas uma vez.

## Requisitos

Requer dispositivo ARM 64 bits (`arm64-v8a`) com Android 15 (minSdk 35) ou superior; o alvo é Android 17 (targetSdk 37). O módulo exige ambiente root compatível e Vector com suporte à libxposed API 102.

- **Galaxy no Android 15 e 16**: suporta ocultar a barra em jogos e pular análise automática em versões compatíveis do Samsung Capture; no Android 16, gravação de tela também funciona quando as estruturas internas coincidem.
- **Galaxy no Android 17 / One UI 9 ou superior**: aplica cada recurso dinamicamente ao identificar as estruturas no SystemUI, Samsung Capture e framework do sistema, sem lista fixa de modelos. Veja as [notas de compatibilidade do Android 17 (japonês)](compatibility/android17.md).

## Instalação e uso

1. Instale o APK assinado pelo [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).
2. Ative o módulo no Vector e selecione Sistema Android, SystemUI e Samsung Capture (no Android 15/16 apenas para capturas de tela, selecione Samsung Capture).
3. Faça uma reinicialização suave ao carregar o módulo no framework do sistema pela primeira vez.
4. Ative o interruptor geral no app e escolha os recursos desejados; as alterações valem a partir da próxima gravação ou captura.

Também acessível em Configurações da Samsung: **Recursos avançados → Capturas e gravações de tela → Configurações personalizadas**.

### Abas e aparência

- Abas **Compartilhado**, **Galaxy**, **Status** e **Sobre** (no modo apenas captura de tela, Compartilhado e inicialização automática ficam ocultos).
- Suporte a Material 3 (claro/escuro), cores dinâmicas **Material You** e tela cheia de **Licenças de código aberto** com busca e cópia.

## Idiomas suportados

O aplicativo oferece suporte completo aos 10 idiomas abaixo. No Android 13 e superior, você também pode definir o idioma individualmente em **Configurações → Aplicativos → Galaxy Capture Tools → Idioma**.

- Inglês (`en`)
- Japonês (`ja`)
- Coreano (`ko`)
- Chinês simplificado (`zh-CN`)
- Chinês tradicional (`zh-TW`)
- Russo (`ru`)
- Português (Brasil) (`pt-BR`)
- Indonésio (`id`)
- Turco (`tr`)
- Espanhol (`es`)

## Inicialização automática, primeiro desbloqueio e compatibilidade

- **Iniciar automaticamente após reiniciar** vem ativado por padrão e restaura apenas os recursos selecionados.
- Hooks que dependem de configurações ou cache aguardam o **primeiro desbloqueio após a inicialização** via evento do sistema, sem polling nem serviços residentes extras.
- Após atualizar um app alvo, abra o Galaxy Capture Tools uma vez até concluir a preparação e reabra o app alvo. O DexKit 2.3.1 localiza alvos dinamicamente e salva em cache por app.

## Estabilidade, desempenho e limitações

- Otimizações em descoberta DexKit, proteção contra falhas (HostGuard / CrashGuard), thread principal do SystemUI, fallbacks de áudio/captura e monitoramento do limite de CPU de análise.
- O APK de lançamento contém apenas `arm64-v8a` e os 10 idiomas suportados, com R8, remoção de metadados desnecessários e assinatura V2/V3.
- A correção de rotação não se aplica ao modo **Parte da tela** da Samsung; alguns conteúdos DRM podem continuar pretos mesmo com o bloqueio removido.
- A captura de áudio de chamadas é experimental e pode não funcionar em chamadas celulares, Bluetooth ou rotas personalizadas.

## Desativação e proteção contra travamentos

Desligue o interruptor geral para pausar todas as extensões preservando ajustes; para desativar totalmente, desmarque no Vector e recarregue os processos alvo. Após falhas repetidas, o HostGuard suspende os hooks; redefina em **Status → Redefinir proteção contra travamentos** e faça uma reinicialização suave.

## Desenvolvimento e licenças

Veja o [guia de desenvolvimento (japonês)](development.md) e o [ambiente de compilação](build-environment.md). Relate problemas em [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) com modelo do dispositivo, versões e passos para reproduzir.

Distribuído sob a [MIT License](../LICENSE). Este não é um aplicativo oficial da Samsung.

[Catálogo de aplicativos OneUI Mods](https://github.com/OneUI-Mods)

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
