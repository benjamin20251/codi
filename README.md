# Codi

Una IA que funciona **dentro de tu teléfono Android**: programa, explica código y charla contigo. Gratis, sin cuenta y sin internet una vez descargada. Lo que escribes no sale del teléfono.

## Instalar

1. Desde el teléfono, descarga **[codi.apk](https://github.com/benjamin20251/codi/releases/latest/download/codi.apk)** y tócalo.
2. Android avisa porque no viene de Play Store: permite instalar desde tu navegador. Si Play Protect pregunta, toca «Analizar».
3. Abre Codi y descarga la IA que quieras, mejor con wifi.

Necesita Android 9 o más nuevo, procesador ARM de 64 bits y 4 GB de memoria.

## Qué IA elegir

| Para | Modelo | Descarga | Licencia |
|---|---|---|---|
| Programar, con 6 GB o más | Qwen 3.5 · 4B | 2,7 GB | Apache 2.0 |
| Programar, con 4 GB | Qwen 2.5 Coder · 1.5B | 1,1 GB | Apache 2.0 |
| Hablar rápido | LFM 2.5 · 1.2B | 0,7 GB | LFM 1.0 |
| Hablar con más naturalidad | LFM 3 · 1.7B | 1,1 GB | LFM 1.0 |

Puedes descargar varias y cambiar de una a otra encima del cuadro de texto. La licencia LFM 1.0 no permite el uso comercial a empresas que ingresen 10 millones de dólares al año o más.

Son IA pequeñas y se equivocan: comprueba los datos y prueba el código.

## Actualizaciones

Al abrirse con internet, Codi pregunta a GitHub si hay una versión nueva. Si la hay, la descarga, comprueba su huella y su firma, y Android te pide confirmar. Tus modelos y conversaciones se conservan. Sin internet funciona igual.

## Para quien quiera tocar el código

- `app/`: la app, en Java y HTML, sin Gradle. `bash app/construir.sh` fabrica `codi.apk` en Windows con Git Bash, el SDK de Android (build-tools 36, android-34) y JDK 25. La primera vez crea una firma propia, así que tu APK no se instala encima del oficial.
- `web.py`: página para compartir el APK por la wifi con un código QR. Pon `codi.apk` al lado y ejecuta `python web.py`.
- `publicar.sh`: publica una versión nueva (solo quien tiene la firma).

El motor es [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT) y los códigos QR usan [segno](https://github.com/heuer/segno) (BSD). Sus licencias están en `licencias/`.
