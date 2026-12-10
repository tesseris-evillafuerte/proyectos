# Torneo Freestyle (MVP Android)

App de mesa para torneos de freestyle callejero. Cualquier organizador crea el torneo; los jueces entran con el **celular del organizador** y un **PIN corto**. La **nube es la fuente de verdad**. UI en español de Perú.

Este repo **no pide un proyecto Firebase** para el demo: el servidor Ktor en el repo hace de nube (OTP de demostración, Firestore-shaped API, WebSocket en la batalla abierta). En producción se puede cambiar por Firebase Auth + Firestore sin tocar el producto.

## Qué incluye

| Rol | Qué puede hacer |
| --- | --- |
| Organizador | Cuenta por celular (OTP demo), CRUD de torneos, PIN, inscripción en mesa el mismo día (sin pagos), armar llave con byes, reloj, confirmar acta |
| Juez | Entra con número + PIN, puntúa réplica a réplica (números 0–10 **o** ganador directo). En la **última réplica no hay “réplica extra”** |
| Público | Fuera del MVP |

Modos de puntaje (ajuste del torneo): `NUMERICO` o `GANADOR_DIRECTO`. Réplicas configurables al crear.

## Cómo correr el servidor (nube del demo)

Java 21+. Desde la raíz del repo:

```bash
./gradlew :server:run
```

- API: `http://localhost:8080/api/...`
- Consola de mesa en el navegador (mismo backend): `http://localhost:8080/`
- Salud: `http://localhost:8080/health`
- Datos: `data/store.json`

El OTP **no se manda por SMS**. La respuesta de `/api/auth/request-otp` trae `demoOtp` y la UI lo muestra.

## Cómo correr la app Android

1. Android Studio o SDK 35. Crea `local.properties`:

```
sdk.dir=/ruta/a/Android/sdk
```

2. Arranca el servidor.
3. Emulador: la URL por defecto es `http://10.0.2.2:8080` (el host de la máquina).
4. Celular físico: en la primera pantalla pega la IP de tu PC, p. ej. `http://192.168.1.20:8080`.
5. Instala:

```bash
./gradlew :androidApp:installDebug
```

O abre el módulo `androidApp` en Android Studio.

## Demo rápido (navegador, mismo producto)

1. `./gradlew :server:run`
2. Abre `http://localhost:8080`
3. Organizador: celular `999111222`, pide código, entra con el OTP demo.
4. **Cargar ejemplo Callao** (8 MCs, cuartos, ganador directo, 3 réplicas) **o** crea el tuyo y publica.
5. En otra pestaña / incógnito: **Soy juez**, mismo celular, el PIN de la ficha, alias. Repite hasta 3 jueces.
6. Organizador: cierra inscripción → arranca → abre una batalla → reloj. Cada juez vota. Confirma el acta.

## Tests del dominio (llave, PIN, última réplica, empate)

```bash
./gradlew :server:test
```

## Qué no está (a propósito)

- Play Store / iOS
- Vista público / barra / DJ
- Pagos (Yape/Plin) dentro de la app
- Firebase real (queda el hueco: Auth teléfono + Firestore). El servidor in-repo es el stand-in de nube para el MVP.
