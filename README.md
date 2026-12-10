# Torneo Freestyle (MVP Android)

App de mesa para torneos de freestyle callejero. Cualquier organizador crea el torneo; los jueces entran con el **celular del organizador** y un **PIN corto**. La **nube es la fuente de verdad**. UI en español de Perú.

Este repo **no pide un proyecto Firebase** para el demo: el servidor Ktor en el repo hace de nube (OTP de demostración, Firestore-shaped API, WebSocket en la batalla abierta). En producción se puede cambiar por Firebase Auth + Firestore sin tocar el producto.

## Qué incluye

| Rol | Qué puede hacer |
| --- | --- |
| Organizador | Cuenta por celular (OTP demo), **configura el torneo** (no hay plantilla fija), PIN, inscripción en mesa el mismo día (sin pagos, **foto opcional**), armar llave con byes, reloj, confirmar acta |
| Juez | Entra con número + PIN. En llave: puntúa réplica a réplica (números 0–10 **o** ganador directo). En filtros: puntaje por MC **o** marca quién pasa del grupo. En la **última réplica no hay “réplica extra”** |
| Público | Fuera del MVP |

El organizador arma cada torneo: modo de puntaje (`NUMERICO` o `GANADOR_DIRECTO`), réplicas, jueces, fase inicial, tamaño de llave. Si hay **filtros**, también elige **MCs por grupo** (2, 3, 4, …) y **cómo se avanza**:

- **Puntaje:** los jueces puntúan a todos del grupo; cuando **terminan todos** los grupos, se arma un ranking y clasifican los mejores.
- **Decisión por filtro:** en **cada grupo** los jueces marcan quién pasa (no hay ranking global).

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
4. **Cargar ejemplo Callao** (8 MCs, cuartos, ganador directo, 3 réplicas) **o** crea el tuyo: elige fase, réplicas, **tamaño de grupo de filtro** y **Puntaje vs Decisión por filtro**.
5. En inscripción: nombre artístico, celular opcional, **foto opcional**. El cobro sigue fuera de la app.
6. En otra pestaña / incógnito: **Soy juez**, mismo celular, el PIN de la ficha, alias. Repite hasta el n° de jueces del torneo.
7. Organizador: cierra inscripción → arranca → abre un **grupo de filtros** o una batalla → reloj.
   - **Puntaje:** el juez pone 0–10 a cada MC del grupo. Recién cuando **todos** los grupos están cerrados aparece el ranking y avanzan los mejores.
   - **Decisión por filtro:** el juez marca quién pasa **en ese grupo**. No hay ranking global.
8. En la llave posterior, cada juez vota réplica a réplica. Confirma el acta. En la última réplica no hay “réplica extra”.

## Tests del dominio (llave, PIN, última réplica, empate)

```bash
./gradlew :server:test
```

## Qué no está (a propósito)

- Play Store / iOS
- Vista público / barra / DJ
- Pagos (Yape/Plin) dentro de la app
- Firebase real (queda el hueco: Auth teléfono + Firestore). El servidor in-repo es el stand-in de nube para el MVP.
