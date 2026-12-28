# Editor de video

Editor personal para subir un video corto, transcribir el habla, corregir subtítulos y exportar clips.

## Cómo usarlo

1. Abre la app. Si es privada, entra con tu sesión de Grok Build.
2. Sube un MP4, WebM o MOV de hasta 15 minutos o 200 MB.
3. Pulsa **Transcribir** y revisa los subtítulos. Puedes cambiar el texto y los tiempos.
4. Marca inicio y fin, elige si quieres quemar los subtítulos y exporta el clip.
5. Descarga el MP4 o el archivo SRT.

Los proyectos quedan guardados al recargar.

## Motor gratuito

- Transcripción: Whisper local (`faster-whisper`, modelo `base`, CPU). Si el servidor no tiene Python/Whisper, el navegador usa Whisper `Xenova/whisper-base` con Transformers.js.
- Recorte y subtítulos quemados: ffmpeg.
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
