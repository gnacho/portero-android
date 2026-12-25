---
type: planning
entity: phase
plan: "rediseno"
phase: 1
status: pending
created: "2026-12-25"
updated: "2026-12-25"
---

# Phase 1: Tema y portada de puertas

> Part of [rediseno](../plan.md)

## Objective

Que la app se abra en la portada "Puertas" con el sistema visual nuevo: tema
claro y oscuro según el sistema, una tarjeta por puerta con su chapa y
"Desliza para abrir", y la barra inferior Puertas / Actividad / Ajustes.

## Scope

### Includes

- Tema Material 3 claro y oscuro con la paleta de la maqueta; preferencia
  Sistema / Claro / Oscuro guardada en DataStore.
- Chapa por puerta: número (texto corto) y color de una paleta fija de 7,
  guardados en el móvil junto al `Server`. Valores por defecto para los
  servidores que ya existen.
- Componente "Desliza para abrir" reutilizable (lo usan también las fases 2 y
  4), que llama a la apertura que ya existe.
- Portada "Puertas": tarjetas con imagen (la que ya se obtiene), chapa, nombre,
  estado y deslizar; "+" que lleva al alta actual; aviso naranja de #43.
- Barra inferior: Puertas, Actividad (la pantalla de historial actual, sin
  rediseñar todavía) y Ajustes (la actual).

### Excludes

- Pantalla de puerta y llamada (fase 2).
- Rediseño de actividad, ajustes y alta (fase 3).
- Edición de número y color desde la UI: llega con los ajustes de puerta en
  la fase 3; en esta fase se asignan por defecto.

## Prerequisites

- [ ] PR #44 (pantalla guiada) fusionado.

## Deliverables

- [ ] Tema nuevo y selector de aspecto.
- [ ] Modelo de chapa persistido y migración sin perder servidores.
- [ ] Componente de deslizar para abrir con test de su lógica de umbral.
- [ ] Portada "Puertas" y barra inferior integradas en `MainActivity`.

## Acceptance Criteria

- [ ] Con un servidor ya configurado, tras actualizar la app se ve su tarjeta
      con chapa por defecto, sin volver a configurar nada.
- [ ] Deslizar hasta el final abre la puerta (verificado en el timbre real);
      soltar antes no abre.
- [ ] El tema sigue al sistema y cambia al elegir Claro u Oscuro.
- [ ] Llamada entrante, escucha permanente, avisos y enlace de compartir
      siguen funcionando igual.
- [ ] `assembleDebug testDebugUnitTest lintDebug` verde y CI verde.

## Dependencies on Other Phases

| Phase | Relationship | Notes |
|-------|-------------|-------|
| 2, 3, 4 | blocks | Tema, chapa y deslizar son la base de todas |
