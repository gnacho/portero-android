---
type: planning
entity: phase
plan: "rediseno"
phase: 4
status: in_progress
created: "2026-12-25"
updated: "2026-12-25"
---

# Phase 4: Puerta Fermax Wi-Box

> Part of [rediseno](../plan.md)

## Objective

Añadir la puerta Fermax Wi-Box como segundo tipo de puerta, servida por el
backend portero, que habla con wibox-daemon (add-on de Home Assistant).

## Scope

### Includes

- Investigación inicial: qué sabe wibox-daemon del timbre (despierto o
  dormido, timbrazo, imagen, directo) y con qué latencia. Resultado escrito
  antes de implementar.
- Backend: modo de puerta Fermax configurado con la URL y el token de
  wibox-daemon (fuera del repo, en `portero.conf`); apertura, estado
  (dormido o despierto), última imagen con su hora, directo a demanda vía
  go2rtc RTSP con credenciales; capacidades reales (sin hablar ni tarjetas;
  llamada solo si la investigación lo permite).
- App: estados "Dormido" y "Despertando el portero..." (hasta 4 min), "Ver en
  directo" a demanda, imagen con su hora, aviso "El portero está dormido" con
  "Abrir al despertar" antes de abrir.

### Excludes

- Hablar por la Wi-Box y gestionar tarjetas (no los ofrece).
- Cambios en wibox-daemon que no sean imprescindibles; si hacen falta, van
  en su repo con su propio PR.

## Prerequisites

- [x] Fase 3 fusionada (capacidades).
- [x] Add-on wibox con token rotado y cámara de HA actualizada (25-Dic-2026).

## Deliverables

- [x] Nota de investigación de wibox-daemon.
- [x] Modo Fermax en el backend con tests contra un wibox-daemon falso.
- [x] Pantallas Fermax en la app.
- [x] Una segunda instancia o configuración del backend para la puerta
      "Piso", desplegada.

## Acceptance Criteria

- [x] Añadir la puerta Fermax desde la app muestra "Encontrado: Fermax Wi-Box"
      con sus capacidades reales.
- [x] Abrir dormida avisa y abre al despertar; abrir despierta abre en el
      momento (verificado en el timbre real).
- [x] El token de wibox-daemon nunca llega al móvil.
- [x] CI verde y backend desplegado.

## Dependencies on Other Phases

| Phase | Relationship | Notes |
|-------|-------------|-------|
| 3 | blocked-by | Capacidades y alta de puerta |

## Estado (25-Dic-2026)

- Nota: [research-wibox-daemon.md](../research-wibox-daemon.md).
- Backend: gnacho/portero#88, desplegado en el CT 226 como `portero-wibox`
  (puerto 8099) con el flujo `wibox` en el go2rtc de Home Assistant.
- App: portada nueva (#61) y pantallas Fermax en `feat/wibox-home`.
- Publicada en `https://portero.cloudless.club/wibox` (misma URL, ruta propia
  en el borde y proxy frpc aparte).
- Pendiente: abrir dormida/despierta y el directo en el timbre real (la nube de
  Fermax da `timeout esperando "login"` todo el día).

## Estado (26-Dic-2026): verificado en el timbre real

- Dormida: `open` da 409 "dormido", `open_when_awake` 202 y abre a los 13 s
  (`open rc=0`, via remote).
- Despierta (con directo): abre en unos 28 s. La apertura por la sesión de vídeo
  no recibe respuesta en 15 s y abre la vía remota (gnacho/wibox-daemon#50).
  El backend ya espera hasta 90 s (gnacho/portero#97) y la app 100 s (#93).
- Directo por `https://portero.cloudless.club/wibox`: h264 352x288 + aac.
- Arreglos del daemon por el camino: sesión rechazada (v0.10.57), discovery con
  502 (v0.10.58) y `wait=0` con sesión viva (v0.10.59).
