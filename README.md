# Editor de video

Editor personal para subir un video corto, transcribir el habla, corregir subtítulos y exportar clips.

## Cómo usarlo

1. Abre la app. Si es privada, entra con tu sesión de Grok Build.
2. Sube un MP4, WebM o MOV de hasta 15 minutos o 200 MB.
3. Pulsa **Transcribir** y revisa los subtítulos. Se ven encima del video. Puedes cambiar el texto, los tiempos y la fuente.
4. Elige el tamaño del lienzo: 1:1, 3:2, 2:3, 4:3, 3:4, 16:9, 9:16 o Personalizado. En el mismo lienzo, arrastra las esquinas del video para agrandarlo o reducirlo sin deformarlo. Los bordes laterales pueden cambiar un solo lado. El video puede quedar más grande que el lienzo; al exportar, lo que queda fuera no se ve. El tamaño del lienzo no cambia al arrastrar. Pulsa **Recortar** para elegir en el lienzo qué parte del video se queda. Arrastra el recuadro de subtítulos para moverlo o dejar el texto en 1, 2 o 3 líneas. También puedes incrustar una imagen o un video y moverlo con el mouse.
5. Marca inicio y fin, elige si quieres quemar los subtítulos y exporta el clip. Un clip largo puede tardar más de un minuto: el editor muestra el avance junto al botón y deja el clip en listo cuando termina. El clip queda guardado en este proyecto, en la lista debajo de Exportar clip. No se crea al lado del video original. Si la exportación falla, el editor muestra el motivo en español.
6. Descarga el MP4 o el archivo SRT. Descargar guarda el clip en la carpeta de descargas del navegador, con el nombre del archivo.

Los proyectos quedan guardados al recargar.

## Motor gratuito

- Transcripción: Whisper local (`faster-whisper`, modelo `base`, CPU). Si el servidor no tiene Python/Whisper, el navegador usa Whisper `Xenova/whisper-base` con Transformers.js.
- Tamaño del video, lienzo y subtítulos quemados: ffmpeg.
- Fuentes de subtítulos: DejaVu y Liberation, incluidas en la app.
- No usa APIs de Grok ni servicios de pago. No pide claves.

## Límites de esta versión

- Un solo usuario; no hay cuentas propias ni cobros.
- El modelo `base` es liviano: puede equivocarse con ruido, acentos fuertes o habla rápida.
- En CPU, un video de varios minutos puede tardar.
- En el navegador, la primera transcripción descarga el modelo (hace falta red hacia Hugging Face).
- Idioma por defecto: español.
- No es un clon completo de Opus Clip: los rangos los marcas tú.

## Desarrollo

```bash
python3 -m pip install faster-whisper numpy
npm install
env -u DATABASE_URL npm run dev
```

La base local usa PGlite en `.pglite/`. En la app publicada se usa Postgres.
