# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools es un módulo experimental de Vector que amplía las funciones de grabación y captura de pantalla en Android estándar y dispositivos Samsung.

Android 15 (API 35) o superior · Solo ARM de 64 bits (`arm64-v8a`) · Los APK de lanzamiento firmados más recientes están disponibles en [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o en [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).

## Funciones principales

### Área de grabación y rotación

- Mantiene las dimensiones iniciales del vídeo y gira la imagen 90° conforme rota el dispositivo para reducir barras negras.
- Ignorar giros de 180° se configura de manera independiente a la corrección de barras negras.
- Permite elegir una aplicación o ventana desde **Área a grabar** de Samsung con un selector dedicado con recientes, lista completa y búsqueda.
- Permite fijar la grabación exclusivamente a la ventana principal seleccionada.

### Audio

- Al grabar una app, elige entre capturar solo el audio de esa app o el audio de todo el dispositivo.
- Permite incluir el audio de llamadas en el audio interno tanto en el grabador estándar de Android como en el de Samsung (desactivado por defecto).
- Graba multimedia y micrófono a la vez o prioriza el micrófono al usar el altavoz; en Samsung Capture también permite ajustar el volumen de grabación.

### Controles y capturas de pantalla

- Ajusta por separado la barra de grabación, la cuenta regresiva y el icono duplicado de duplicación a la derecha.
- Mueve el indicador de grabación de Samsung a la derecha manteniendo el toque para detener (modo vertical, desactivado por defecto).
- Reduce la aparición de controles en grabaciones al rotar y en capturas consecutivas.
- Configura por separado la omisión de restricciones para capturas y grabaciones de pantalla (ambas desactivadas por defecto).
- Oculta la barra de captura en juegos u omite el análisis automático inmediatamente después de capturar.
- **Limitar el análisis posterior de capturas al 10% de CPU** (requiere root): limita el proceso de análisis de Samsung al 10% del tiempo total de CPU de todos los núcleos mediante un monitor con espera exponencial eficiente sin lanzar subshells constantes.
- Mantiene en memoria el proceso de capturas de Samsung Capture o SystemUI para reducir el retraso al capturar (consume RAM adicional) y puede liberar automáticamente cachés de GPU/gráficos mediante DexKit tras cerrar la barra.
- Los cambios se sincronizan con **Ajustes personalizados** de Samsung Capture.

Desde la v0.4.15, el efecto de cristal de los controles lo gestiona [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools), importando los ajustes previos una sola vez.

## Requisitos

Requiere un dispositivo ARM de 64 bits (`arm64-v8a`) con Android 15 (minSdk 35) o superior; el SDK objetivo es Android 17 (targetSdk 37). El módulo necesita un entorno root compatible y Vector con libxposed API 102.

- **Galaxy con Android 15 y 16**: admite ocultar la barra en juegos y omitir el análisis automático en versiones compatibles de Samsung Capture; Android 16 también admite grabación de pantalla cuando las estructuras internas coinciden.
- **Galaxy con Android 17 / One UI 9 o superior**: aplica cada función dinámicamente al coincidir las estructuras en SystemUI, Samsung Capture y el framework del sistema sin listas fijas de modelos. Consulta las [notas de compatibilidad de Android 17 (japonés)](compatibility/android17.md).

## Instalación y uso

1. Instala el APK firmado desde [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases).
2. Activa el módulo en Vector y selecciona Sistema Android, SystemUI y Samsung Capture (en Android 15/16 solo para capturas, selecciona Samsung Capture).
3. Realiza un reinicio suave la primera vez que cargues el módulo en el framework del sistema.
4. Activa el interruptor general en la app y elige las funciones deseadas; los cambios se aplican en la siguiente grabación o captura.

También puedes acceder desde los Ajustes de Samsung en **Funciones avanzadas → Capturas y grabaciones de pantalla → Ajustes personalizados**.

### Pestañas y apariencia

- Incluye las pestañas **Compartido**, **Galaxy**, **Estado** y **Acerca de** (en modo solo capturas se ocultan Compartido y el inicio automático).
- Admite temas claro/oscuro de Material 3, colores dinámicos **Material You** y vista a pantalla completa de **Licencias de código abierto** con búsqueda y copia.

## Idiomas compatibles

La aplicación admite por completo los 10 idiomas siguientes. En Android 13 y posteriores, también puedes elegir el idioma de forma independiente desde **Ajustes → Aplicaciones → Galaxy Capture Tools → Idioma**.

- Inglés (`en`)
- Japonés (`ja`)
- Coreano (`ko`)
- Chino simplificado (`zh-CN`)
- Chino tradicional (`zh-TW`)
- Ruso (`ru`)
- Portugués (Brasil) (`pt-BR`)
- Indonesio (`id`)
- Turco (`tr`)
- Español (`es`)

## Inicio automático, primer desbloqueo y compatibilidad

- **Iniciar automáticamente tras reiniciar** viene activado por defecto y solo restaura las funciones seleccionadas.
- Los hooks dependientes de ajustes o caché aguardan el **primer desbloqueo tras el arranque** mediante notificación del sistema, sin sondeos ni servicios residentes adicionales.
- Tras actualizar una app objetivo, abre Galaxy Capture Tools una vez hasta terminar la preparación y luego reabre la app objetivo. DexKit 2.3.1 localiza los objetivos dinámicamente y guarda caché por aplicación.

## Estabilidad, rendimiento y limitaciones

- Se han optimizado el descubrimiento con DexKit, la protección contra fallos (HostGuard / CrashGuard), las rutas críticas del hilo principal de SystemUI, los respaldos de audio/captura y la monitorización del límite de CPU del análisis de capturas.
- El APK de lanzamiento incluye solo `arm64-v8a` y los 10 idiomas compatibles, utiliza R8 para reducir código y recursos, excluye metadatos innecesarios y cuenta con firma V2/V3.
- La corrección de rotación no se aplica al modo **Parte de la pantalla** de Samsung; cierto contenido DRM puede seguir viéndose en negro aunque se omitan restricciones.
- La grabación de audio de llamadas es experimental y puede no funcionar con llamadas celulares, Bluetooth o rutas de audio personalizadas.

## Desactivación y protección contra fallos

Apaga el interruptor general para detener todas las extensiones conservando los ajustes; para desactivarlo por completo, apágalo en Vector y recarga los procesos objetivo. Ante fallos repetidos, HostGuard suspende los hooks; tras resolver la causa, usa **Estado → Restablecer protección contra fallos** y realiza un reinicio suave.

## Desarrollo y licencias

Consulta la [guía de desarrollo (japonés)](development.md) y el [entorno de compilación](build-environment.md). Informa de problemas en [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) indicando modelo del dispositivo, versiones y pasos de reproducción.

Publicado bajo [MIT License](../LICENSE). No es una aplicación oficial de Samsung.

[Catálogo de aplicaciones OneUI Mods](https://github.com/OneUI-Mods)

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
