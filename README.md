# Torneo Freestyle (MVP Android)

App de mesa para torneos de freestyle callejero. Cualquier organizador crea el torneo; los jueces entran con el **celular del organizador** y un **PIN corto**. La **nube es la fuente de verdad**. UI en español de Perú.

Este repo **no pide un proyecto Firebase** para el demo: el servidor Ktor en el repo hace de nube (OTP de demostración, Firestore-shaped API, WebSocket en la batalla abierta). En producción se puede cambiar por Firebase Auth + Firestore sin tocar el producto.

## Qué incluye

| Rol | Qué puede hacer |
| --- | --- |
| Organizador | Cuenta por celular (OTP demo), **configura el torneo** (no hay plantilla fija), PIN, inscripción en mesa el mismo día (sin pagos, **foto opcional**), armar llave con byes, reloj, confirmar acta |
| Juez | Entra con número + PIN. En llave: puntúa réplica a réplica (números 0–10 **o** ganador directo). En filtros: puntaje por MC **o** marca quién pasa del grupo. En la **última réplica no hay “réplica extra”** |
| Público | Fuera del MVP |

El organizador se registra **una vez**. Después, Organizador abre **Crear torneo** o **Torneos** (sin OTP otra vez). Cada torneo se arma **por fase**: nombre, qué fases incluir (filtros, octavos, cuartos, semis, final) y, en cada una, tamaño de grupo, cuántos pasan, réplicas y selección (**puntaje** o **selección directa**). Ejemplos: filtros 4 pasan 2; octavos 3 pasa 1; cuartos 2 pasa 1. En **Torneos**, el más reciente va primero y cada fila tiene **Entrar**. Adentro: **Inscripciones** y la lista de fases. Entrar a una fase muestra los grupos sorteados según esa config.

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
3. Primera pantalla: solo **Organizador** o **Juez**.
4. Organizador (primera vez): celular `999111222`, pide código, entra. La siguiente vez **no pide login**.
5. **Crear torneo** o **Torneos**. Al crear: nombre + fases (grupo, cuántos pasan, réplicas, puntaje o selección directa).
6. **Torneos**: el más reciente primero, botón **Entrar**. Adentro: **Inscripciones** y las fases.
7. Publica. En Inscripciones: **Agregar** / **Eliminar**, foto opcional. Cierra inscripción (sortea grupos) y arranca.
8. Otra pestaña: **Juez**, mismo celular, PIN, alias. Ves la **lista de grupos** de la fase en juego.
9. En cada grupo, puntaje o selección directa según la fase. En la última réplica no hay “réplica extra”.

## Tests del dominio (llave, PIN, última réplica, empate)

```bash
./gradlew :server:test
```

## Qué no está (a propósito)

- Play Store / iOS
- Vista público / barra / DJ
- Pagos (Yape/Plin) dentro de la app
- Firebase real (queda el hueco: Auth teléfono + Firestore). El servidor in-repo es el stand-in de nube para el MVP.
