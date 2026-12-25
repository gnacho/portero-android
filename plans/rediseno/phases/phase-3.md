---
type: planning
entity: phase
plan: "rediseno"
phase: 3
status: pending
created: "2026-12-25"
updated: "2026-12-25"
---

# Phase 3: Actividad, ajustes y alta de puerta

> Part of [rediseno](../plan.md)

## Objective

Completar la navegación nueva: actividad común a todas las puertas, ajustes
generales y por puerta, alta de puerta que enseña lo que puede hacer, y
personas y tarjetas con el estilo nuevo. Introduce las capacidades publicadas
por el backend.

## Scope

### Includes

- Backend `portero`: endpoint de capacidades (tipo de puerta y lista de
  capacidades) para un token de dispositivo; tests Go.
- App: modelo de capacidades leído del backend, con valores por defecto si el
  backend es antiguo (todas para Hikvision).
- Actividad: entradas de todas las puertas mezcladas por día (Hoy, Ayer...)
  con chips de filtro por puerta; iconos por tipo (llamada perdida, abierta,
  tarjeta, tarjeta rechazada, movimiento).
- Ajustes: bloque "Este móvil podría no sonar" con el estado de #43 y
  "Arreglar", "Mis puertas", "Añadir una puerta", "Aspecto".
- Ajustes de una puerta: nombre, número, color, "Sonar en este móvil",
  "Avisar si hay movimiento" con sensibilidad (lo que ya hace el PUT motion),
  "Lo que puede hacer" según capacidades, servidor.
- Añadir puerta: tras validar el servidor, "Encontrado: <tipo>" con sus
  capacidades, chapa (número y color) y "Guardar puerta".
- Personas y tarjetas con el estilo nuevo (misma funcionalidad de hoy).

### Excludes

- Tipo de puerta Fermax en backend y app (fase 4).

## Prerequisites

- [ ] Fase 2 fusionada.

## Deliverables

- [ ] Endpoint de capacidades desplegado en el CT 226.
- [ ] Pantallas de actividad, ajustes, ajustes de puerta, alta y personas.
- [ ] Tests de agrupación de actividad y de capacidades por defecto.

## Acceptance Criteria

- [ ] "Sonar en este móvil" apagado: la llamada no suena pero aparece en
      Actividad.
- [ ] Cambiar número y color de una puerta se refleja en portada, puerta y
      llamada.
- [ ] Con el backend sin el endpoint (versión anterior), la app sigue
      funcionando con capacidades por defecto.
- [ ] CI verde en los dos repos; backend desplegado y verificado con curl.

## Dependencies on Other Phases

| Phase | Relationship | Notes |
|-------|-------------|-------|
| 2 | blocked-by | Pantalla de puerta |
| 4 | blocks | La puerta Fermax se describe con capacidades |
