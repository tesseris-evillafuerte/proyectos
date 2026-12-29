# Editor de video

Editor personal para subir un video corto, transcribir el habla, corregir subtítulos y exportar clips.

## Cómo usarlo

1. Abre la app. Si es privada, entra con tu sesión de Grok Build.
2. En la pantalla de inicio ya aparecen dos casillas, marcadas por defecto: **Generar subtítulos** y **Generar clips**. Elige o suelta un MP4, WebM o MOV de hasta 15 minutos o 200 MB. Las casillas siguen visibles y puedes cambiarlas antes de **Subir video**.
3. Si **Generar subtítulos** está marcado, la carga también genera los subtítulos. Quedan en una sola línea para editar inicio, fin y texto. Si la casilla está desmarcada, puedes transcribir después con **Transcribir**.
4. Si **Generar clips** está marcado, el video se parte en clips de máximo 30 segundos, cortados en los silencios de la voz y sin partir una frase. Si una frase dura más de 30 segundos, ese clip queda entero y el editor lo dice. Los clips quedan en la lista del proyecto, listos para descargar.
5. Elige el tamaño del lienzo: 1:1, 3:2, 2:3, 4:3, 3:4, 16:9, 9:16 o Personalizado. En el mismo lienzo, arrastra las esquinas del video para agrandarlo o reducirlo sin deformarlo. Los bordes laterales pueden cambiar un solo lado. El video puede quedar más grande que el lienzo; al exportar, lo que queda fuera no se ve. El tamaño del lienzo no cambia al arrastrar. Pulsa **Recortar** para elegir en el lienzo qué parte del video se queda. Arrastra el recuadro de subtítulos para moverlo o dejar el texto en 1, 2 o 3 líneas. También puedes incrustar una imagen o un video y moverlo con el mouse.
6. Marca inicio y fin, elige si quieres quemar los subtítulos y exporta el clip. Un clip largo se exporta por partes: el editor muestra el avance junto al botón y deja el clip en listo cuando termina. El clip queda guardado en este proyecto, en la lista debajo de Exportar clip. No se crea al lado del video original. Si la exportación falla, el editor muestra el motivo en español.
7. Descarga el MP4 o el archivo SRT. Descargar guarda el clip en la carpeta de descargas del navegador, con el nombre del archivo.

Los proyectos quedan guardados al recargar.

## Motor gratuito

- Transcripción: Whisper local (`faster-whisper`, modelo `small`, CPU). El editor muestra qué modelo se usó. Si el servidor no tiene Python/Whisper, el navegador intenta Whisper `Xenova/whisper-small` y, si no puede, usa `whisper-base` y lo dice.
- Tamaño del video, lienzo y subtítulos quemados: ffmpeg.
- Fuentes de subtítulos: DejaVu y Liberation, incluidas en la app.
- No usa APIs de Grok ni servicios de pago. No pide claves.

## Límites de esta versión

- Un solo usuario; no hay cuentas propias ni cobros.
- Whisper `small` es más fiel que `base` en CPU, pero puede tardar y todavía puede equivocarse con habla rápida o ruido.
- En CPU, un video de varios minutos puede tardar. La transcripción avanza por partes y se puede continuar al recargar.
- En el navegador, la primera transcripción descarga el modelo (hace falta red hacia Hugging Face).
- Idioma por defecto: español.
- Los clips automáticos se cortan en los silencios de la voz. También puedes marcar inicio y fin a mano.

## Desarrollo

```bash
python3 -m pip install faster-whisper numpy
python3 scripts/ensure_whisper.py
npm install
env -u DATABASE_URL npm run dev
```

La base local usa PGlite en `.pglite/`. En la app publicada se usa Postgres.
