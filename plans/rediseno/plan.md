---
type: planning
entity: plan
plan: "rediseno"
status: active
created: "2026-12-25"
updated: "2026-12-25"
---

# Plan: rediseño de la app

## Problem / Context

La app es hoy una pantalla oscura por servidor portero (Hikvision), con la
llamada, la cámara, personas y ajustes colgando de un menú. Cada servidor es una
puerta, pero la app no la presenta así: no hay chapa ni color por puerta, abrir
es un botón suelto, la actividad está separada por servidor y una puerta Fermax
Wi-Box (wibox-daemon) no tiene cabida.

La maqueta del rediseño está en
`Mi Nube/Proyectos/android/portero/Portero rediseño de la app - App.html`
(prototipo de 14 pantallas); las capturas renderizadas están en
[`design/`](design/) (`p0.jpg` a `p5.jpg`, en orden).

## Target Outcome

Una app organizada por **puertas**: cada una con su chapa (número y color), su
pantalla, su llamada en su color y "Desliza para abrir"; una actividad común con
filtros; ajustes por puerta; y puertas de dos tipos, Hikvision y Fermax Wi-Box,
cada una mostrando solo lo que puede hacer.

## Guiding Decisions & Constraints

- Una puerta = un servidor portero configurado en la app (lo que hoy es
  `Server`). Número y color de la chapa se guardan en el móvil.
- La puerta Fermax se sirve **a través del backend portero** (`gnacho/portero`),
  que habla con wibox-daemon. La app mantiene un solo protocolo y un solo
  token; wibox-daemon no se expone al móvil.
- Lo que muestra cada puerta sale de sus **capacidades**, que publica el backend
  (avisar cuando llaman, abrir, saber si está abierta, ver, oír, hablar, dejarla
  abierta, gestionar tarjetas).
- Tema por defecto: **seguir el sistema**, con Claro y Oscuro en Ajustes.
- Sin nube de terceros: se mantiene el diseño actual de escucha permanente.
- Textos solo en castellano (la app no tiene inglés hoy).
- Flujo de siempre por fase: issue en inglés, rama, build y tests, PR
  `Closes #N`, CI verde, squash, release cuando el usuario lo apruebe.

### Scope-Bounding Assumptions

- La pantalla guiada "Para que el timbre suene" (#43, PR #44) y los parches de
  seguridad (#45) están en `main` antes de empezar la fase 1; el aviso naranja
  de la portada y `CallActivity` se reutilizan, no se rehacen.
- Detectar el timbrazo de la Wi-Box depende de lo que wibox-daemon pueda
  saber del timbre; si no puede, la puerta Fermax entra sin llamada entrante
  (ver riesgos).

## Requirements

### Functional

- [ ] Portada "Puertas": una tarjeta por puerta con imagen (en directo o la
      última, con su hora), chapa, estado (cerrada, dormido...) y "Desliza para
      abrir"; botón "+" para añadir puerta; aviso si el móvil podría no sonar.
- [ ] Barra inferior Puertas / Actividad / Ajustes.
- [ ] Pantalla de puerta: imagen, tira de cámaras extra, deslizar para abrir,
      hablar por el portero, dejarla abierta, personas y tarjetas, probar el
      timbre, lo último.
- [ ] Llamada a pantalla completa en el color de la puerta: contestar o
      rechazar, hablando con tiempo, deslizar para abrir, aviso "También llaman
      en..." con atender, variante de solo escucha cuando la puerta no permite
      hablar.
- [ ] Actividad común a todas las puertas, por días, con filtro por puerta.
- [ ] Ajustes: estado de lo que necesita el móvil para sonar, mis puertas,
      añadir puerta, aspecto (sistema, claro, oscuro).
- [ ] Ajustes de una puerta: nombre, número, color, sonar en este móvil,
      avisar si hay movimiento con sensibilidad, lo que puede hacer.
- [ ] Añadir puerta: detecta el tipo y enseña lo que puede hacer antes de
      guardarla con su chapa.
- [ ] Puerta Fermax: estado dormido y despertando, "Ver en directo" a
      demanda, aviso antes de abrir dormida ("Abrir al despertar").

### Non-Functional

- [ ] No se rompe nada de lo que ya funciona con el Hikvision: llamada con el
      móvil bloqueado vía `CallActivity`, escucha permanente, avisos, enlace
      para compartir, actualizador.
- [ ] Contraste suficiente en los dos temas para los colores de chapa.

## Scope

### In Scope

- App `portero-android`: todas las pantallas de la maqueta.
- Backend `portero`: endpoint de capacidades y el tipo de puerta Fermax que
  habla con wibox-daemon.

### Out of Scope

- Cambiar wibox-daemon salvo lo imprescindible para la fase 4.
- iOS, web, idiomas distintos del castellano.
- Cambiar el mecanismo de escucha o meter push de nube.

## Definition of Done

- [ ] Las 4 fases fusionadas, con CI verde y publicadas en releases.
- [ ] Probado en el Honor del usuario: portada, puerta, llamada real con el
      móvil bloqueado y desbloqueado, abrir deslizando, tema claro y oscuro.
- [ ] Una puerta Fermax real añadida y abriendo desde la app.
- [ ] Memoria (`portero.md`) actualizada con lo aprendido.

## Testing Strategy

- [ ] Tests unitarios de la lógica pura nueva (modelo de puerta y chapa,
      capacidades, agrupación de actividad por día y puerta, estado de
      deslizar).
- [ ] `./gradlew assembleDebug testDebugUnitTest lintDebug` en cada PR; CI.
- [ ] Backend: tests Go del endpoint de capacidades y del cliente wibox contra
      un wibox-daemon falso (`httptest`).
- [ ] Prueba manual en el Honor con APK release firmado (`adb install -r`).

## Phases

| Phase | Title | Contribution | Why Separate | Detail | Status |
|-------|-------|--------------|--------------|--------|--------|
| 1 | Tema y portada de puertas | Sistema visual nuevo, puertas con chapa, barra inferior, deslizar para abrir | Base que usan todas las demás pantallas; se publica sola | [Fase 1](phases/phase-1.md) (#47) | pending |
| 2 | Puerta y llamada | Pantalla de puerta y llamadas rediseñadas | Toca el camino crítico de la llamada; conviene probarlo aislado | [Fase 2](phases/phase-2.md) (#48) | pending |
| 3 | Actividad, ajustes y alta de puerta | Actividad común, ajustes por puerta, añadir puerta con capacidades | Necesita el endpoint de capacidades del backend | [Fase 3](phases/phase-3.md) (#49, backend gnacho/portero#85) | pending |
| 4 | Puerta Fermax Wi-Box | Segundo tipo de puerta vía backend | Depende de las capacidades y de investigar wibox-daemon | [Fase 4](phases/phase-4.md) (#50, backend gnacho/portero#86) | pending |

## Risks & Open Questions

| Risk/Question | Impact | Mitigation/Answer |
|---------------|--------|-------------------|
| ¿Puede wibox-daemon saber cuándo llaman a la Wi-Box? | Sin eso, la puerta Fermax no tiene llamada entrante | Investigarlo al empezar la fase 4; si no se puede, la puerta Fermax sale sin "Avisar cuando llaman" y la capacidad lo refleja |
| La Wi-Box duerme y tarda hasta 4 min en despertar | Abrir o ver en directo no es inmediato | Estados "Dormido"/"Despertando" y confirmación "Abrir al despertar", como en la maqueta |
| Deslizar para abrir sobre la pantalla de bloqueo | Abrir sin querer | Umbral de deslizamiento al final del recorrido y vibración al confirmar |

## Changelog

### 2026-12-25

- Plan creado a partir de la maqueta. Decisiones del usuario: Fermax vía
  backend, 4 fases en este orden, tema según el sistema.
