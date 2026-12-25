---
type: research
plan: "rediseno"
phase: 4
created: "2026-12-25"
---

# Qué sabe wibox-daemon de la Wi-Box (fase 4)

Fuente: código de `gnacho/wibox-daemon` en `6317f0e` (add-on 0.10.55) y
pruebas contra el add-on de casa el 25-Dic-2026.

## API (puerto 8087, todo con token salvo `/health`)

| Ruta | Qué da | Notas |
|------|--------|-------|
| `GET /status` | `device_online`, `devices_checked`, `cloud_ok`, `cloud_error`, `video_session`, `video_frames`, `warm_active`, `last_open` | `device_online` sale de la última lista del cloud (cada `cloud_check`, 600 s por defecto): no es instantáneo. |
| `GET /open` | Abre. Espera a que el timbre despierte (hasta `remote_budget`, 240 s) | `wait=0`: 503 al momento si el último chequeo lo vio dormido. 429 con `retry_after_s` si se acaba de abrir (`open_cooldown`). 502 si falla el cloud. |
| `GET /snapshot.jpg?token=` | Fotograma en vivo **solo** si hay sesión de vídeo | Sin sesión devuelve una imagen de relleno (200 igualmente). |
| `GET /devices` | Lista del cloud | 502 si el cloud falla. |

## Directo

- go2rtc del add-on: `rtsp://<rtsp_username>:<rtsp_password>@<haos>:8556/wibox`,
  que lanza `wibox-daemon -video -video-audio` bajo demanda (vídeo H264 y
  audio G711A).
- Conectar cuesta: unos 2 minutos hasta que el túnel da imagen cuando el timbre
  está dormido (bitácora del 2-Nov y del 7-Nov); el timbre se duerme a los ~30 s
  sin sesión, y la "ventana caliente" (`warm_seconds`, 180 s) mantiene el túnel.
- Una sola sesión de vídeo a la vez (cerrojo `video_lock`).

## Lo que NO sabe

- **Timbrazos**: no hay detección ni endpoint. La Wi-Box avisa por el push del
  fabricante, que no tenemos. Sin capacidad `ring`.
- **Hablar**: solo existe la orden de línea `-talk` (WAV por LAN), no una API.
  Sin capacidad `talk`.
- Tarjetas, historial y movimiento: nada.

## Estado medido el 25-Dic-2026

`cloud_ok:false` (`timeout esperando "login"`), `device_online:false` todo el
día. Con el token válido `/snapshot.jpg` da 200 y con uno falso 401.

## Decisiones para el backend

- Modo Fermax si hay `WIBOX_URL`; el token (`WIBOX_TOKEN`/`WIBOX_TOKEN_FILE`)
  no sale nunca del servidor.
- Capacidades: `open`, `video`, `listen`, `wake` (la puerta duerme). Tipo
  `fermax_wibox`.
- Abrir: `open` usa `wait=0` (409 `asleep` si duerme); `open_when_awake` lanza
  la apertura larga en segundo plano y el estado la refleja (`opening`, último
  resultado).
- Imagen: solo se pide a wibox-daemon con sesión de vídeo activa (si no, es el
  relleno); el backend guarda la última buena con su hora.
- Directo por el go2rtc de Home Assistant con un flujo `wibox` hacia el RTSP del
  add-on (con su clave), servido por el WHEP del backend como el Hikvision.
