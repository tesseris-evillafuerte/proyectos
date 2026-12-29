# Editor de video

Editor personal para subir un video corto, transcribir el habla, corregir subtítulos y exportar clips.

## Cómo usarlo

1. Abre la app. Si es privada, entra con tu sesión de Grok Build.
2. En la pantalla de inicio ya aparecen dos casillas, marcadas por defecto: **Generar subtítulos** y **Generar clips**. Elige o suelta un MP4, WebM o MOV de hasta 15 minutos o 200 MB. Las casillas siguen visibles y puedes cambiarlas antes de **Subir video**.
3. Al pulsar **Subir video**, la pantalla de carga muestra dos barras: lectura del video y transcripción. El editor no se abre hasta que termine esa carga. Si **Generar subtítulos** está marcado, la transcripción ocurre en esa carga y los subtítulos quedan en una sola línea para editar inicio, fin y texto. Si la casilla está desmarcada, la barra de transcripción dice **No se pidió** y puedes transcribir después con **Transcribir**.
4. Si **Generar clips** está marcado, los clips también se arman durante esa misma carga. Duran alrededor de 30 segundos, se cortan en los silencios de la voz y no parten una frase si hay un silencio cerca. Un clip puede pasar un poco de 30 segundos solo para no partir una frase, sin llegar a un minuto. Si no hay silencios claros, el video igual se parte en tramos de unos 30 segundos. Si el último resto es corto, se junta con el clip anterior solo si el resultado sigue cerca de 30 segundos; si no, se busca un corte mejor. El avance de los clips aparece debajo de las dos barras. Al terminar, la lista de clips queda a la izquierda y el clip elegido se edita a la derecha: tamaño, fuente, subtítulos, lienzo y recorte. Si **Generar clips** está desmarcado, después de la carga se abre el editor de siempre, con un solo video.
5. Elige el tamaño del lienzo: 1:1, 3:2, 2:3, 4:3, 3:4, 16:9, 9:16 o Personalizado. En el mismo lienzo, arrastra las esquinas del video para agrandarlo o reducirlo sin deformarlo. Los bordes laterales pueden cambiar un solo lado. El video puede quedar más grande que el lienzo; al exportar, lo que queda fuera no se ve. El tamaño del lienzo no cambia al arrastrar. Pulsa **Recortar** para elegir en el lienzo qué parte del video se queda. Arrastra el recuadro de subtítulos para moverlo o dejar el texto en 1, 2 o 3 líneas. El texto empieza arriba del recuadro. En el panel de subtítulos puedes elegir la fuente, el tamaño, la negrita y el color; eso se ve en el lienzo y queda igual al exportar. También puedes incrustar una imagen o un video y moverlo con el mouse.
6. Marca inicio y fin, elige si quieres quemar los subtítulos y exporta el clip. Un clip largo se exporta por partes: el editor muestra el avance junto al botón y deja el clip en listo cuando termina. El clip queda guardado en este proyecto. Si pediste clips, la lista está en el panel izquierdo; si no, queda debajo de Exportar clip. No se crea al lado del video original. Si la exportación falla, el editor muestra el motivo en español.
7. Descarga el MP4 con el icono de descarga, en la misma línea del nombre del clip, o baja el archivo SRT. El icono guarda el clip en la carpeta de descargas del navegador, con el nombre del archivo.

Los proyectos quedan guardados al recargar.

## Motor gratuito

- Transcripción: Whisper local (`faster-whisper`, modelo `small`, CPU). El editor muestra qué modelo se usó. Si el servidor no tiene Python/Whisper, el navegador intenta Whisper `Xenova/whisper-small` y, si no puede, usa `whisper-base` y lo dice.
- Tamaño del video, lienzo y subtítulos quemados: ffmpeg.
- Fuentes de subtítulos: DejaVu, Liberation, Noto Sans, Noto Serif, Arimo, Tinos y Cousine, incluidas en la app.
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
