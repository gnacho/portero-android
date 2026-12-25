---
type: planning
entity: phase
plan: "rediseno"
phase: 2
status: pending
created: "2026-12-25"
updated: "2026-12-25"
---

# Phase 2: Puerta y llamada

> Part of [rediseno](../plan.md)

## Objective

Rediseñar la pantalla de una puerta y las pantallas de llamada según la
maqueta, sin romper el camino crítico de la llamada (móvil bloqueado,
`CallActivity`, escucha permanente).

## Scope

### Includes

- Pantalla de puerta: cabecera con chapa y acceso a sus ajustes, imagen en
  directo, tira de cámaras extra (las `devices` que ya publica el backend),
  estado, deslizar para abrir, "Hablar por el portero", "Dejarla abierta",
  "Personas y tarjetas", "Probar el timbre" (llamada simulada local) y "Lo
  último" (las últimas entradas del historial de esa puerta).
- Llamada en el color de la puerta: "Llaman en <puerta>", imagen, deslizar
  para abrir, Rechazar / Contestar; "Hablando, m:ss" con micrófono y Colgar.
- Aviso "También llaman en <otra puerta>" con "Atender" cuando suenan dos.
- Variante de solo escucha ("En esta puerta puedes oír, pero no hablar",
  botón Escuchar) cuando la puerta no tiene la capacidad de hablar. Hasta la
  fase 3 las capacidades son fijas por tipo (Hikvision = todas).

### Excludes

- Endpoint de capacidades del backend (fase 3).
- Puerta Fermax (fase 4).

## Prerequisites

- [ ] Fase 1 fusionada.

## Deliverables

- [ ] Pantalla de puerta nueva, accesible desde su tarjeta.
- [ ] `CallScreen` rediseñada, usada por `MainActivity` y `CallActivity`.
- [ ] Gestión de dos llamadas simultáneas en `CallService`/UI.
- [ ] "Probar el timbre" que hace sonar el móvil sin pasar por el timbre.

## Acceptance Criteria

- [ ] Llamada real con el móvil bloqueado: suena, se ve en el color de la
      puerta, se contesta, se habla, se abre deslizando y al colgar vuelve al
      bloqueo.
- [ ] Rechazar y colgar paran el tono y el micrófono (comportamiento de #45).
- [ ] Probar el timbre suena igual que una llamada real.
- [ ] CI verde.

## Dependencies on Other Phases

| Phase | Relationship | Notes |
|-------|-------------|-------|
| 1 | blocked-by | Tema, chapa y deslizar |
| 3 | blocks | Los ajustes de puerta se abren desde esta pantalla |
